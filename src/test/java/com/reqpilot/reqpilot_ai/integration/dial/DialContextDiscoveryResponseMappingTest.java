package com.reqpilot.reqpilot_ai.integration.dial;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.reqpilot.reqpilot_ai.agent.discovery.ContextDiscoveryResponse;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * The Context Discovery response contract through the DIAL adapter: the JSON schema sent to the
 * model names every field the agent reads, and model JSON maps onto the record.
 */
class DialContextDiscoveryResponseMappingTest {

	private final AtomicReference<Prompt> sentPrompt = new AtomicReference<>();

	@Test
	void sendsSchemaWithAllFieldsAndMapsModelJsonIncludingMissingFields() {
		var gateway = new DialLlmGateway(prompt -> {
			sentPrompt.set(prompt);
			return new ChatResponse(List.of(new Generation(new AssistantMessage("""
					```json
					{"confirmedFacts": [{"statement": "Membership is free.", "sourceIds": ["US-LOY-01"],
					                     "quote": "Membership is free of charge."}],
					 "knowledgeGaps": [{"description": "Earning rate is undefined."}],
					 "clarificationQuestions": [{"question": "How many points per euro?", "rationale": "US-LOY-03",
					                             "relatedSourceIds": ["US-LOY-03"]}]}
					```"""))));
		});

		ContextDiscoveryResponse response = gateway.generateStructured(LlmPrompt.of("System", "Data"),
				ContextDiscoveryResponse.class);

		assertThat(sentPrompt.get().getUserMessage().getText()).contains("confirmedFacts", "sourceIds", "quote",
				"knowledgeGaps", "relatedSourceIds", "assumptions", "basedOnSourceIds", "clarificationQuestions",
				"rationale");
		assertThat(response.confirmedFacts()).containsExactly(new ContextDiscoveryResponse.Fact("Membership is free.",
				List.of("US-LOY-01"), "Membership is free of charge."));
		assertThat(response.knowledgeGaps()).singleElement()
			.satisfies(gap -> assertThat(gap.relatedSourceIds()).isNull());
		assertThat(response.assumptions()).as("a missing list stays null so the agent reports it").isNull();
		assertThat(response.clarificationQuestions()).hasSize(1);
	}

}
