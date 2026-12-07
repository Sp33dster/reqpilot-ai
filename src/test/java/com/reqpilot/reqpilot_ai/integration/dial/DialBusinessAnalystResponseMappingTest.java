package com.reqpilot.reqpilot_ai.integration.dial;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import org.junit.jupiter.api.Test;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

/**
 * The Business Analyst response contract through the DIAL adapter: the JSON schema sent to the
 * model names the fields the agent reads, and model JSON maps onto the record.
 */
class DialBusinessAnalystResponseMappingTest {

	private final AtomicReference<Prompt> sentPrompt = new AtomicReference<>();

	@Test
	void sendsSchemaWithAllFieldsAndMapsModelJson() {
		var gateway = new DialLlmGateway(prompt -> {
			sentPrompt.set(prompt);
			return new ChatResponse(List.of(new Generation(new AssistantMessage("""
					{"businessRequirements": [{"id": "BR-001", "statement": "S", "basis": "PROPOSED",
					                           "factIds": [], "sourceIds": ["US-LOY-03"], "assumptionIds": ["A-1"]}],
					 "userStories": [{"id": "US-001", "businessRequirementId": "BR-001", "role": "a member",
					                  "capability": "c", "benefit": "b", "basis": "PROPOSED"}],
					 "acceptanceCriteria": [{"id": "AC-001", "userStoryId": "US-001", "given": "g", "when": "w",
					                         "then": "t", "basis": "PROPOSED"}],
					 "scopeBoundaries": [{"kind": "OUT_OF_SCOPE", "description": "Guests", "basis": "PROPOSED"}]}"""))));
		});

		BusinessAnalystResponse response = gateway.generateStructured(LlmPrompt.of("System", "Data"),
				BusinessAnalystResponse.class);

		assertThat(sentPrompt.get().getUserMessage().getText()).contains("businessRequirements", "userStories",
				"acceptanceCriteria", "scopeBoundaries", "additionalAssumptions", "additionalQuestions",
				"businessRequirementId", "userStoryId", "capability", "benefit", "given", "when", "then", "basis",
				"factIds", "assumptionIds", "questionIds", "kind");
		assertThat(response.businessRequirements()).singleElement().satisfies(requirement -> {
			assertThat(requirement.id()).isEqualTo("BR-001");
			assertThat(requirement.assumptionIds()).containsExactly("A-1");
		});
		assertThat(response.userStories().getFirst().factIds()).isNull();
		assertThat(response.acceptanceCriteria().getFirst().then()).isEqualTo("t");
		assertThat(response.additionalAssumptions()).isNull();
	}

}
