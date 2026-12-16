package com.reqpilot.reqpilot_ai.agent.qa;

import static com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures.SPECIFICATION;
import static com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures.validAnswer;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.agent.AgentModels;
import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.BusinessRequirement;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.Grounding;
import com.reqpilot.reqpilot_ai.agent.RequirementBasis;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalRisk;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.TestScenario;
import com.reqpilot.reqpilot_ai.agent.TestScenarioType;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse.BlockedCriterionItem;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse.EdgeCaseItem;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse.Risk;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse.Scenario;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmPrompt;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class TechnicalQaAgentTest {

	private final LlmGateway llmGateway = mock(LlmGateway.class);

	private final TechnicalQaAgent agent = new TechnicalQaAgent(llmGateway, AgentModels.DEFAULT);

	@Test
	void mapsTestScenariosLinkedToAcceptanceCriteria() {
		TechnicalSpecification spec = execute(validAnswer());

		assertThat(spec.specification()).isSameAs(SPECIFICATION);
		assertThat(spec.promptVersion()).isEqualTo("technical-qa/v2");
		assertThat(spec.testScenarios()).extracting(TestScenario::id)
			.containsExactly("TC-001", "TC-002", "TC-003", "TC-004", "TC-005");
		assertThat(spec.scenariosFor("AC-001")).extracting(TestScenario::type)
			.containsExactly(TestScenarioType.HAPPY_PATH, TestScenarioType.SECURITY);
		assertThat(spec.testScenarios().getFirst()).satisfies(scenario -> {
			assertThat(scenario.acceptanceCriterionId()).isEqualTo("AC-001");
			assertThat(scenario.title()).isEqualTo("Guest is asked to register");
			assertThat(scenario.text()).isEqualTo(
					"Given a guest on the loyalty page, when they choose to join, then they are asked to create an account.");
			assertThat(scenario.isPending()).isFalse();
		});
		assertThat(spec.technicalQuestions()).extracting("id").containsExactly("TQ-001");
		assertThat(spec.edgeCases()).singleElement()
			.satisfies(edgeCase -> assertThat(edgeCase.scenarioIds()).containsExactly("TC-004"));
	}

	@Test
	void coversEveryTestableCriterionAndBlocksCriteriaWithOpenBusinessQuestions() {
		TechnicalSpecification spec = execute(validAnswer());

		assertThat(spec.scenariosFor("AC-001")).isNotEmpty();
		assertThat(spec.scenariosFor("AC-002")).isNotEmpty();
		assertThat(spec.blockedCriteria()).containsExactly(
				new BlockedCriterion("AC-003", List.of("Q-2"), TechnicalQaOutputMapper.DERIVED_BLOCK_REASON));
		assertThat(spec.scenariosFor("AC-003")).singleElement()
			.satisfies(scenario -> assertThat(scenario.pendingQuestionIds()).containsExactly("Q-2"));
	}

	@Test
	void keepsUnresolvedBusinessRulesUnresolvedEvenIfTheModelPresentsThemAsDecided() {
		var answer = validAnswer();
		answer.testScenarios().set(4, new Scenario("TC-005", "AC-003", "HAPPY_PATH", "Refund", "a member",
				"the order is refunded", "all points are removed", List.of()));

		TechnicalSpecification spec = execute(answer);

		assertThat(spec.isBlocked("AC-003")).isTrue();
		assertThat(spec.scenariosFor("AC-003")).singleElement().satisfies(scenario -> {
			assertThat(scenario.isPending()).isTrue();
			assertThat(scenario.pendingQuestionIds()).containsExactly("Q-2");
		});
	}

	@Test
	void acceptsABlockedCriterionInsteadOfScenarios() {
		var answer = validAnswer();
		answer.testScenarios().remove(4);
		answer.blockedCriteria().add(new BlockedCriterionItem("AC-002", List.of("TQ-001"),
				"The triggering payment event is not defined."));
		answer.testScenarios().removeIf(scenario -> "AC-002".equals(scenario.acceptanceCriterionId()));
		answer.edgeCases().clear();

		TechnicalSpecification spec = execute(answer);

		assertThat(spec.blockedCriteria()).extracting(BlockedCriterion::acceptanceCriterionId)
			.containsExactly("AC-002", "AC-003");
		assertThat(spec.scenariosFor("AC-003")).isEmpty();
	}

	@Test
	void preservesTechnicalRisksAsNonBindingAssessments() {
		TechnicalSpecification spec = execute(validAnswer());

		assertThat(spec.risks()).singleElement().satisfies(risk -> {
			assertThat(risk.id()).isEqualTo("TR-001");
			assertThat(risk.severity()).isEqualTo(TechnicalRisk.Severity.HIGH);
			assertThat(risk.description()).isEqualTo("Duplicate payment events may credit points twice.");
			assertThat(risk.recommendation()).isEqualTo("Consider deduplicating payment events by event id.");
			assertThat(risk.relatedCriterionIds()).containsExactly("AC-002");
			assertThat(risk.questionIds()).containsExactly("TQ-001");
		});
		assertThat(spec.specification().businessRequirements()).isEqualTo(SPECIFICATION.businessRequirements());
	}

	@Test
	void rejectsUnknownAcceptanceCriterionReferences() {
		assertViolations(answer -> answer.testScenarios()
			.set(0, new Scenario("TC-001", "AC-099", "HAPPY_PATH", "T", "g", "w", "t", null)),
				"testScenarios[0].acceptanceCriterionId does not refer to a defined item");
	}

	@Test
	void rejectsDuplicateTestScenarioIds() {
		assertViolations(answer -> answer.testScenarios()
			.set(1, new Scenario("TC-001", "AC-001", "NEGATIVE", "T", "g", "w", "t", null)),
				"testScenarios[1].id duplicates TC-001");
	}

	@Test
	void detectsMissingTestCoverage() {
		assertViolations(answer -> {
			answer.testScenarios().removeIf(scenario -> "AC-002".equals(scenario.acceptanceCriterionId()));
			answer.edgeCases().clear();
		}, "AC-002 has no test scenario and is not blocked");
	}

	@Test
	void rejectsInvalidIdsTypesAndReferences() {
		assertViolations(answer -> {
			answer.testScenarios().set(0, new Scenario("TC-1", "AC-001", "SMOKE", "T", "g", "w", "t", List.of("Q-9")));
			answer.technicalRisks().set(0, new Risk("TR-001", "D", "CRITICAL", null, List.of("AC-009"), null));
			answer.edgeCases().set(0, new EdgeCaseItem("EC-001", "D", null, List.of("TC-099")));
			answer.blockedCriteria().add(new BlockedCriterionItem("AC-001", List.of(), "Undecided."));
		}, "blockedCriteria[0].questionIds is missing", "testScenarios[0].id must match TC-\\d{3}",
				"testScenarios[0].type must be one of " + List.of(TestScenarioType.values()),
				"testScenarios[0].pendingQuestionIds[0] is not a known id",
				"technicalRisks[0].severity must be one of " + List.of(TechnicalRisk.Severity.values()),
				"technicalRisks[0].relatedCriterionIds[0] is not a known id",
				"edgeCases[0].scenarioIds[0] is not a known id");
	}

	@Test
	void rejectsMissingLists() {
		given(llmGateway.generateStructured(any(), eq(TechnicalQaResponse.class)))
			.willReturn(new TechnicalQaResponse(null, null, null, null, null));

		assertThatThrownBy(() -> agent.execute(SPECIFICATION)).isInstanceOf(AgentOutputValidationException.class)
			.satisfies(ex -> assertThat(((AgentOutputValidationException) ex).getViolations()).containsExactly(
					"testScenarios is missing", "technicalRisks is missing", "edgeCases is missing",
					"AC-001 has no test scenario and is not blocked", "AC-002 has no test scenario and is not blocked"));
	}

	@Test
	void sendsSpecificationAndBlockedCriteriaAsUntrustedData() {
		execute(validAnswer());

		ArgumentCaptor<LlmPrompt> prompt = ArgumentCaptor.forClass(LlmPrompt.class);
		verify(llmGateway).generateStructured(prompt.capture(), eq(TechnicalQaResponse.class));
		String user = prompt.getValue().userMessage();
		assertThat(prompt.getValue().systemInstruction()).contains("Never invent an expected result");
		assertThat(user).contains("<untrusted_data>", "\"acceptanceCriteria\": [{\"id\":\"AC-001\"",
				"\"blockedCriteria\": [{\"acceptanceCriterionId\":\"AC-003\",\"questionIds\":[\"Q-2\"]}]",
				"\"questionIds\":[\"Q-2\"]", "\"basis\":\"SOURCE_GROUNDED\"", "\"clarificationQuestions\": [{\"id\":\"Q-2\"")
			.doesNotContain("{{");
	}

	@Test
	void addsBlockingQuestionsEvenIfTheScenarioListsOtherPendingQuestions() {
		var answer = validAnswer();
		answer.testScenarios().set(4, new Scenario("TC-005", "AC-003", "EDGE_CASE", "Refund", "a member",
				"the order is refunded", "all points are removed", List.of("TQ-001")));

		TechnicalSpecification spec = execute(answer);

		assertThat(spec.scenariosFor("AC-003")).singleElement()
			.satisfies(scenario -> assertThat(scenario.pendingQuestionIds()).containsExactly("TQ-001", "Q-2"));
	}

	@Test
	void blocksCriteriaWhoseStoryOrBusinessRequirementDependsOnOpenQuestions() {
		var requirementOnQ2 = new BusinessRequirement("BR-002", "Members collect points for paid orders.",
				new Grounding(RequirementBasis.PROPOSED, List.of(), List.of(), List.of("A-1"), List.of("Q-2")));
		var specification = withSpecification(SPECIFICATION.context(),
				List.of(SPECIFICATION.businessRequirements().getFirst(), requirementOnQ2));
		given(llmGateway.generateStructured(any(), eq(TechnicalQaResponse.class))).willReturn(validAnswer());

		TechnicalSpecification spec = agent.execute(specification);

		assertThat(spec.blockedCriteria()).extracting(BlockedCriterion::acceptanceCriterionId)
			.containsExactly("AC-002", "AC-003");
		assertThat(spec.scenariosFor("AC-002")).isNotEmpty()
			.allSatisfy(scenario -> assertThat(scenario.pendingQuestionIds()).contains("Q-2"));
		assertThat(agent.render(specification).userMessage()).contains(
				"\"blockedCriteria\": [{\"acceptanceCriterionId\":\"AC-002\",\"questionIds\":[\"Q-2\"]},"
						+ "{\"acceptanceCriterionId\":\"AC-003\",\"questionIds\":[\"Q-2\"]}]");
	}

	@Test
	void passesDocumentChunksAsDocumentSources() {
		RequirementContext base = SPECIFICATION.context();
		var chunk = new ContextSource(
				new SourceReference(SourceReference.SourceType.DOCUMENT_CHUNK, "api-conventions#5", null), null, null,
				true, "API conventions › Idempotency and concurrency (api-conventions v3.0)",
				"Requests that create orders, payments or refunds require an Idempotency-Key header.");
		var context = new RequirementContext(base.request(), base.project(),
				Stream.concat(base.sources().stream(), Stream.of(chunk)).toList(),
				base.confirmedFacts(), base.knowledgeGaps(), base.assumptions(), base.clarificationQuestions(),
				base.promptVersion());
		var specification = new RequirementSpecification(context, SPECIFICATION.businessRequirements(),
				SPECIFICATION.userStories(), SPECIFICATION.acceptanceCriteria(), SPECIFICATION.scopeBoundaries(),
				SPECIFICATION.assumptions(), SPECIFICATION.clarificationQuestions(), SPECIFICATION.unaddressedFactIds(),
				SPECIFICATION.promptVersion());

		LlmPrompt prompt = agent.render(specification);

		String data = prompt.userMessage();
		assertThat(data.substring(data.indexOf("\"existingRequirements\""), data.indexOf("\"documentSources\"")))
			.contains("\"id\":\"US-LOY-01\"")
			.doesNotContain("api-conventions#5");
		assertThat(data.substring(data.indexOf("\"documentSources\"")))
			.startsWith("\"documentSources\": [{\"id\":\"api-conventions#5\",\"type\":\"DOCUMENT_CHUNK\"");
		assertThat(prompt.systemInstruction()).contains("CONFIRMED sections are binding project");
	}

	@Test
	void acceptsARepeatedDerivedBlockWithoutQuestions() {
		var answer = validAnswer();
		answer.blockedCriteria().add(new BlockedCriterionItem("AC-003", List.of(), null));
		answer.blockedCriteria().add(new BlockedCriterionItem("AC-003", List.of("TQ-001"), "Also technical."));

		TechnicalSpecification spec = execute(answer);

		assertThat(spec.blockedCriteria()).containsExactly(new BlockedCriterion("AC-003", List.of("Q-2", "TQ-001"),
				TechnicalQaOutputMapper.DERIVED_BLOCK_REASON));
		assertThat(spec.scenariosFor("AC-003").getFirst().pendingQuestionIds()).containsExactly("Q-2", "TQ-001");
	}

	@Test
	void rejectsIdsOfExistingRequirementsAndTellsTheModelSo() {
		var existing = new ContextSource(SourceReference.userStory("TC-001"), null, "LOYALTY", true,
				"A story whose key looks like a test scenario id.");
		RequirementContext base = SPECIFICATION.context();
		var context = new RequirementContext(base.request(), base.project(),
				List.of(base.sources().getFirst(), existing), base.confirmedFacts(), base.knowledgeGaps(),
				base.assumptions(), base.clarificationQuestions(), base.promptVersion());
		var specification = withSpecification(context, SPECIFICATION.businessRequirements());
		given(llmGateway.generateStructured(any(), eq(TechnicalQaResponse.class))).willReturn(validAnswer());

		assertThatThrownBy(() -> agent.execute(specification)).isInstanceOf(AgentOutputValidationException.class)
			.satisfies(ex -> assertThat(((AgentOutputValidationException) ex).getViolations())
				.containsExactly("testScenarios[0].id TC-001 is already the id of an existing requirement"));
		assertThat(agent.render(specification).systemInstruction())
			.contains("Never reuse the id of an existing\n  requirement");
	}

	private static RequirementSpecification withSpecification(RequirementContext context,
			List<BusinessRequirement> requirements) {
		return new RequirementSpecification(context, requirements, SPECIFICATION.userStories(),
				SPECIFICATION.acceptanceCriteria(), SPECIFICATION.scopeBoundaries(), SPECIFICATION.assumptions(),
				SPECIFICATION.clarificationQuestions(), SPECIFICATION.unaddressedFactIds(),
				SPECIFICATION.promptVersion());
	}

	private TechnicalSpecification execute(TechnicalQaResponse answer) {
		given(llmGateway.generateStructured(any(), eq(TechnicalQaResponse.class))).willReturn(answer);
		return agent.execute(SPECIFICATION);
	}

	private void assertViolations(Consumer<TechnicalQaResponse> breakAnswer, String... violations) {
		var answer = validAnswer();
		breakAnswer.accept(answer);
		given(llmGateway.generateStructured(any(), eq(TechnicalQaResponse.class))).willReturn(answer);

		assertThatThrownBy(() -> agent.execute(SPECIFICATION)).isInstanceOf(AgentOutputValidationException.class)
			.satisfies(ex -> assertThat(((AgentOutputValidationException) ex).getViolations())
				.containsExactlyInAnyOrder(violations));
	}

}
