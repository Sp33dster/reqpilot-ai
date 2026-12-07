package com.reqpilot.reqpilot_ai.integration.dial;

import java.util.ArrayList;
import java.util.List;

import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import com.reqpilot.reqpilot_ai.shared.llm.LlmResponseFormatException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;

/**
 * {@link LlmGateway} backed by Spring AI's {@link ChatModel} configured for DIAL.
 *
 * <p>Structured output uses {@link BeanOutputConverter}: the JSON schema of the target type is
 * appended to the user message and the answer is parsed with Jackson. This works with every
 * DIAL deployment, independent of provider-native {@code response_format} support.
 *
 * <p>Only sizes and durations are logged, never prompt or response content. Exceptions carry no
 * raw cause, because SDK and Jackson exceptions may contain response bodies or model output
 * (see {@link ProviderFailures}).
 */
class DialLlmGateway implements LlmGateway {

	private static final Logger log = LoggerFactory.getLogger(DialLlmGateway.class);

	private final ChatModel chatModel;

	DialLlmGateway(ChatModel chatModel) {
		this.chatModel = chatModel;
	}

	@Override
	public String generateText(LlmPrompt prompt) {
		return call(prompt.systemInstruction(), prompt.userMessage());
	}

	@Override
	public <T> T generateStructured(LlmPrompt prompt, Class<T> responseType) {
		var converter = new BeanOutputConverter<>(responseType);
		String answer = call(prompt.systemInstruction(), prompt.userMessage() + "\n\n" + converter.getFormat());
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

	private String call(@Nullable String systemInstruction, String userMessage) {
		List<Message> messages = new ArrayList<>(2);
		if (systemInstruction != null) {
			messages.add(new SystemMessage(systemInstruction));
		}
		messages.add(new UserMessage(userMessage));

		long start = System.nanoTime();
		ChatResponse response;
		try {
			response = chatModel.call(new Prompt(messages));
		}
		catch (RuntimeException ex) {
			throw new LlmGatewayException("LLM chat request failed (" + ProviderFailures.describe(ex) + ")");
		}
		String answer = textOf(response);
		if (answer == null || answer.isBlank()) {
			throw new LlmGatewayException("LLM returned an empty response");
		}
		if (log.isDebugEnabled()) {
			log.debug("LLM chat call completed in {} ms (request {} chars, response {} chars)",
					(System.nanoTime() - start) / 1_000_000, userMessage.length(), answer.length());
		}
		return answer;
	}

	private static @Nullable String textOf(@Nullable ChatResponse response) {
		if (response == null) {
			return null;
		}
		Generation generation = response.getResult();
		return generation == null ? null : generation.getOutput().getText();
	}

}
