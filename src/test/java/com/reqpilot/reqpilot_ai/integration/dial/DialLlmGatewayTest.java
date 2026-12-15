package com.reqpilot.reqpilot_ai.integration.dial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import com.reqpilot.reqpilot_ai.shared.llm.LlmResponseFormatException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsage;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsageMeter;
import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.DefaultUsage;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

class DialLlmGatewayTest {

	record Capital(String country, String city) {
	}

	private final AtomicReference<Prompt> lastPrompt = new AtomicReference<>();

	private DialLlmGateway gatewayAnswering(String answer) {
		ChatModel chatModel = prompt -> {
			lastPrompt.set(prompt);
			return new ChatResponse(List.of(new Generation(new AssistantMessage(answer))));
		};
		return new DialLlmGateway(chatModel);
	}

	@Test
	void reportsModelAndTokenUsageOfTheCall() {
		ChatModel chatModel = prompt -> new ChatResponse(List.of(new Generation(new AssistantMessage("pong"))),
				ChatResponseMetadata.builder().model("claude-sonnet-5-5-20261101").usage(new DefaultUsage(120, 30, 150)).build());

		try (LlmUsageMeter.Scope scope = LlmUsageMeter.open()) {
			new DialLlmGateway(chatModel).generateText(LlmPrompt.of("ping"));

			assertThat(scope.usage()).isEqualTo(new LlmUsage(1, List.of("claude-sonnet-5-5-20261101"), 120L, 30L, 150L));
		}
	}

	@Test
	void reportsZeroTokensAsUnknown() {
		ChatModel chatModel = prompt -> new ChatResponse(List.of(new Generation(new AssistantMessage("pong"))),
				ChatResponseMetadata.builder().model("claude").usage(new DefaultUsage(null, null)).build());

		try (LlmUsageMeter.Scope scope = LlmUsageMeter.open()) {
			new DialLlmGateway(chatModel).generateText(LlmPrompt.of("ping"));

			assertThat(scope.usage()).isEqualTo(new LlmUsage(1, List.of("claude"), null, null, null));
		}
	}

	@Test
	void reportsTheDeploymentAndUnknownTokensWhenTheProviderSendsNoUsage() {
		try (LlmUsageMeter.Scope scope = LlmUsageMeter.open()) {
			gatewayAnswering("pong").generateText(LlmPrompt.of("ping"));

			assertThat(scope.usage()).isEqualTo(new LlmUsage(1, List.of("test-deployment"), null, null, null));
		}
	}

	@Test
	/** {@code Usage.getTotalTokens()} counts a missing part as 0 (DefaultUsage even stores 0). */
	void neverTakesATotalThatCountsAMissingPartAsZero() {
		ChatModel chatModel = prompt -> new ChatResponse(List.of(new Generation(new AssistantMessage("pong"))),
				ChatResponseMetadata.builder().usage(new Usage() {

					@Override
					public Integer getPromptTokens() {
						return 120;
					}

					@Override
					public Integer getCompletionTokens() {
						return null;
					}

					@Override
					public Object getNativeUsage() {
						return Map.of();
					}

				}).build());

		try (LlmUsageMeter.Scope scope = LlmUsageMeter.open()) {
			new DialLlmGateway(chatModel).generateText(LlmPrompt.of("ping"));

			assertThat(scope.usage()).isEqualTo(new LlmUsage(1, List.of("test-deployment"), 120L, null, null));
		}
	}

	@Test
	void returnsPlainTextAndSendsSystemAndUserMessages() {
		var gateway = gatewayAnswering("pong");

		String answer = gateway.generateText(LlmPrompt.of("Be brief.", "ping"));

		assertThat(answer).isEqualTo("pong");
		assertThat(lastPrompt.get().getInstructions()).extracting(message -> message.getMessageType())
			.containsExactly(MessageType.SYSTEM, MessageType.USER);
		assertThat(lastPrompt.get().getUserMessage().getText()).isEqualTo("ping");
	}

	@Test
	void sendsOnlyUserMessageWithoutSystemInstruction() {
		var gateway = gatewayAnswering("pong");

		gateway.generateText(LlmPrompt.of("ping"));

		assertThat(lastPrompt.get().getInstructions()).extracting(message -> message.getMessageType())
			.containsExactly(MessageType.USER);
	}

	@Test
	void passesCurlyBracesVerbatimInsteadOfTreatingThemAsTemplate() {
		var gateway = gatewayAnswering("ok");

		gateway.generateText(LlmPrompt.of("Return {\"a\": {b}} unchanged"));

		assertThat(lastPrompt.get().getUserMessage().getText()).isEqualTo("Return {\"a\": {b}} unchanged");
	}

	@Test
	void mapsJsonAnswerToRecordAndAppendsJsonSchemaToPrompt() {
		var gateway = gatewayAnswering("{\"country\":\"France\",\"city\":\"Paris\"}");

		Capital capital = gateway.generateStructured(LlmPrompt.of("Capital of France?"), Capital.class);

		assertThat(capital).isEqualTo(new Capital("France", "Paris"));
		assertThat(lastPrompt.get().getUserMessage().getText()).startsWith("Capital of France?")
			.contains("JSON Schema")
			.contains("\"country\"", "\"city\"");
	}

	@Test
	void acceptsJsonWrappedInMarkdownCodeBlock() {
		var gateway = gatewayAnswering("```json\n{\"country\":\"Poland\",\"city\":\"Warsaw\"}\n```");

		Capital capital = gateway.generateStructured(LlmPrompt.of("Capital of Poland?"), Capital.class);

		assertThat(capital).isEqualTo(new Capital("Poland", "Warsaw"));
	}

	@Test
	void rejectsNonJsonAnswerForStructuredResponse() {
		var gateway = gatewayAnswering("The capital of France is Paris.");

		assertThatThrownBy(() -> gateway.generateStructured(LlmPrompt.of("Capital of France?"), Capital.class))
			.isInstanceOf(LlmResponseFormatException.class)
			.hasMessageContaining("Capital")
			.hasMessageContaining("at line 1")
			.hasMessageNotContaining("Paris")
			.hasNoCause()
			.satisfies(ex -> assertThat(((LlmResponseFormatException) ex).getResponseType()).isEqualTo(Capital.class));
	}

	@Test
	void rejectsJsonOfWrongShapeForStructuredResponse() {
		var gateway = gatewayAnswering("[1, 2, 3]");

		assertThatThrownBy(() -> gateway.generateStructured(LlmPrompt.of("Capital of France?"), Capital.class))
			.isInstanceOf(LlmResponseFormatException.class);
	}

	@Test
	void rejectsBlankAnswer() {
		var gateway = gatewayAnswering("  ");

		assertThatThrownBy(() -> gateway.generateText(LlmPrompt.of("ping")))
			.isInstanceOf(LlmGatewayException.class)
			.hasMessageContaining("empty");
	}

	@Test
	void rejectsResponseWithoutGenerations() {
		var gateway = new DialLlmGateway(prompt -> new ChatResponse(List.of()));

		assertThatThrownBy(() -> gateway.generateText(LlmPrompt.of("ping")))
			.isInstanceOf(LlmGatewayException.class);
	}

	@Test
	void wrapsProviderFailureWithoutLeakingPrompt() {
		var gateway = new DialLlmGateway(prompt -> {
			throw new IllegalStateException("provider body echoing the confidential prompt");
		});

		assertThatThrownBy(() -> gateway.generateText(LlmPrompt.of("confidential feature description")))
			.isInstanceOf(LlmGatewayException.class)
			.isNotInstanceOf(LlmResponseFormatException.class)
			.hasMessageContaining("IllegalStateException")
			.hasMessageNotContaining("confidential")
			.hasNoCause();
	}

}
