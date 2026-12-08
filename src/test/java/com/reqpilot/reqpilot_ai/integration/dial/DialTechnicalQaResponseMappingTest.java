package com.reqpilot.reqpilot_ai.integration.dial;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * The Technical &amp; QA response contract through the DIAL adapter: the JSON schema sent to the
 * model names the fields the agent reads, and model JSON maps onto the record.
 */
class DialTechnicalQaResponseMappingTest {

	private final AtomicReference<Prompt> sentPrompt = new AtomicReference<>();

	@Test
	void sendsSchemaWithAllFieldsAndMapsModelJson() {
		var gateway = new DialLlmGateway(prompt -> {
			sentPrompt.set(prompt);
			return new ChatResponse(List.of(new Generation(new AssistantMessage("""
					{"testScenarios": [{"id": "TC-001", "acceptanceCriterionId": "AC-001", "type": "HAPPY_PATH",
					                    "title": "T", "given": "g", "when": "w", "then": "t",
					                    "pendingQuestionIds": ["Q-1"]}],
					 "blockedCriteria": [{"acceptanceCriterionId": "AC-002", "questionIds": ["Q-1"], "reason": "r"}],
					 "technicalRisks": [{"id": "TR-001", "description": "d", "severity": "HIGH"}],
					 "edgeCases": []}"""))));
		});

		TechnicalQaResponse response = gateway.generateStructured(LlmPrompt.of("System", "Data"),
				TechnicalQaResponse.class);

		assertThat(sentPrompt.get().getUserMessage().getText()).contains("testScenarios", "acceptanceCriterionId",
				"type", "title", "given", "when", "then", "pendingQuestionIds", "blockedCriteria", "reason",
				"technicalRisks", "severity", "recommendation", "relatedCriterionIds", "edgeCases", "scenarioIds",
				"technicalQuestions", "rationale");
		assertThat(response.testScenarios()).singleElement().satisfies(scenario -> {
			assertThat(scenario.acceptanceCriterionId()).isEqualTo("AC-001");
			assertThat(scenario.pendingQuestionIds()).containsExactly("Q-1");
		});
		assertThat(response.blockedCriteria().getFirst().questionIds()).containsExactly("Q-1");
		assertThat(response.technicalRisks().getFirst().recommendation()).isNull();
		assertThat(response.edgeCases()).isEmpty();
		assertThat(response.technicalQuestions()).isNull();
	}

}
