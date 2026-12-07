package com.reqpilot.reqpilot_ai.integration.dial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import com.reqpilot.reqpilot_ai.shared.llm.LlmResponseFormatException;
import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.MessageType;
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
