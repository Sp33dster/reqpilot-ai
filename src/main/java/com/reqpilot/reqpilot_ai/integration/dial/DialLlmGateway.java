package com.reqpilot.reqpilot_ai.integration.dial;

import java.util.ArrayList;
import java.util.List;

import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException.Reason;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import com.reqpilot.reqpilot_ai.shared.llm.LlmResponseFormatException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsageMeter;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.EmptyUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.openai.OpenAiChatOptions;

/**
 * {@link LlmGateway} backed by Spring AI's {@link ChatModel} configured for DIAL.
 *
 * <p>Structured output uses {@link BeanOutputConverter}: the JSON schema of the target type is
 * appended to the user message and the answer is parsed with Jackson. This works with every
 * DIAL deployment, independent of provider-native {@code response_format} support.
 *
 * <p>Every call is logged at INFO when it starts (deployment, host, request size) and when it ends
 * (duration, response size) or fails (duration, cause chain, hint), so a stuck or failing request
 * can be located. Only sizes and durations are logged, never prompt or response content. Exceptions carry no
 * raw cause, because SDK and Jackson exceptions may contain response bodies or model output
 * (see {@link ProviderFailures}).
 */
class DialLlmGateway implements LlmGateway {

	private static final Logger log = LoggerFactory.getLogger(DialLlmGateway.class);

	private final ChatModel chatModel;

	private final String deployment;

	private final String host;

	/**
	 * @param deployment DIAL deployment (chat model id), for logs and error messages
	 * @param host scheme, host and port of DIAL (no path, no credentials), for logs and error messages
	 */
	DialLlmGateway(ChatModel chatModel, String deployment, String host) {
		this.chatModel = chatModel;
		this.deployment = deployment;
		this.host = host;
	}

	/** For tests that do not care about the deployment in logs. */
	DialLlmGateway(ChatModel chatModel) {
		this(chatModel, "test-deployment", "test-host");
	}

	@Override
	public String generateText(LlmPrompt prompt) {
		return call(prompt.systemInstruction(), prompt.userMessage(), prompt.model());
	}

	@Override
	public <T> T generateStructured(LlmPrompt prompt, Class<T> responseType) {
		var converter = new BeanOutputConverter<>(responseType);
		String answer = call(prompt.systemInstruction(), prompt.userMessage() + "\n\n" + converter.getFormat(),
				prompt.model());
		T result;
		try {
			result = converter.convert(answer);
		}
		catch (RuntimeException ex) {
			throw new LlmResponseFormatException(responseType, "LLM response cannot be mapped to "
					+ responseType.getSimpleName() + " (" + ProviderFailures.describeParseFailure(ex) + ")");
		}
		if (result == null) {
			throw new LlmResponseFormatException(responseType,
					"LLM response mapped to null for " + responseType.getSimpleName());
		}
		return result;
	}

	/**
	 * @param model chat model of this call (DIAL deployment); {@code null} = the configured default deployment
	 */
	private String call(@Nullable String systemInstruction, String userMessage, @Nullable String model) {
		String target = model == null ? deployment : model;
		// the default deployment needs no per-call options: the request is exactly as configured
		boolean otherModel = !target.equals(deployment);
		List<Message> messages = new ArrayList<>(2);
		if (systemInstruction != null) {
			messages.add(new SystemMessage(systemInstruction));
		}
		messages.add(new UserMessage(userMessage));

		int requestChars = userMessage.length() + (systemInstruction == null ? 0 : systemInstruction.length());
		log.info("DIAL chat call started: deployment {} at {} ({} request chars)", target, host, requestChars);
		long start = System.nanoTime();
		ChatResponse response;
		try {
			response = chatModel.call(otherModel ? new Prompt(messages, optionsFor(target)) : new Prompt(messages));
		}
		catch (RuntimeException ex) {
			long elapsedMs = elapsedMs(start);
			String cause = ProviderFailures.describe(ex);
			Reason reason = ProviderFailures.reasonOf(ex);
			log.warn("DIAL chat call to deployment {} at {} failed after {} ms ({}): {}", target, host, elapsedMs,
					reason, cause);
			throw new LlmGatewayException(reason, "LLM chat request to deployment " + target + " at " + host
					+ " failed after " + elapsedMs + " ms (" + cause + ")");
		}
		String answer = textOf(response);
		if (answer == null || answer.isBlank()) {
			log.warn("DIAL chat call to deployment {} returned an empty response after {} ms", target,
					elapsedMs(start));
			throw new LlmGatewayException(Reason.INVALID_RESPONSE, "LLM returned an empty response");
		}
		log.info("DIAL chat call completed in {} ms ({} response chars)", elapsedMs(start), answer.length());
		recordUsage(response, target);
		return answer;
	}

	/**
	 * Reports model id and token counts of a completed call. Usage metadata is optional: no usage,
	 * an {@link EmptyUsage}, zero prompt tokens or other missing values are reported as unknown
	 * ({@code null}), never as 0.
	 */
	private void recordUsage(ChatResponse response, String requestedDeployment) {
		ChatResponseMetadata metadata = response.getMetadata();
		String model = metadata == null || metadata.getModel() == null || metadata.getModel().isBlank()
				? requestedDeployment
				: metadata.getModel();
		Usage usage = metadata == null ? null : metadata.getUsage();
		// A real call always uses prompt tokens: 0 means the provider sent no usage (DefaultUsage stores
		// missing counts as 0), so it is reported as unknown.
		if (usage == null || usage instanceof EmptyUsage || usage.getPromptTokens() == null
				|| usage.getPromptTokens() == 0) {
			LlmUsageMeter.recordChatCall(model, null, null, null);
			return;
		}
		Integer prompt = usage.getPromptTokens();
		Integer completion = usage.getCompletionTokens();
		// Usage.getTotalTokens() counts a missing value as 0: only trust it when both parts are known
		Integer total = prompt != null && completion != null ? usage.getTotalTokens() : null;
		LlmUsageMeter.recordChatCall(model, prompt, completion, total);
	}

	/**
	 * The default options of the chat model with another model. Spring AI uses the options of a
	 * prompt instead of the defaults (it does not merge them), so the defaults are copied and only
	 * the model changes. In Microsoft Foundry mode (DIAL) the deployment name takes precedence over
	 * the model in the request, so both are set; the client puts it into the URL path
	 * ({@code /openai/deployments/{model}/chat/completions}).
	 */
	private ChatOptions optionsFor(String model) {
		OpenAiChatOptions.Builder builder = chatModel.getDefaultOptions() instanceof OpenAiChatOptions defaults
				? defaults.mutate() : OpenAiChatOptions.builder();
		return builder.model(model).deploymentName(model).build();
	}

	private static long elapsedMs(long startNanos) {
		return (System.nanoTime() - startNanos) / 1_000_000;
	}

	private static @Nullable String textOf(@Nullable ChatResponse response) {
		if (response == null) {
			return null;
		}
		Generation generation = response.getResult();
		return generation == null ? null : generation.getOutput().getText();
	}

}
