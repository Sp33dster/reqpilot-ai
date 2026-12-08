package com.reqpilot.reqpilot_ai.agent.qa;

import static com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures.SPECIFICATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;

import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.BusinessRequirement;
import com.reqpilot.reqpilot_ai.agent.EdgeCase;
import com.reqpilot.reqpilot_ai.agent.Grounding;
import com.reqpilot.reqpilot_ai.agent.RequirementBasis;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalRisk;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.TestScenario;
import com.reqpilot.reqpilot_ai.agent.TestScenarioType;
import org.junit.jupiter.api.Test;

/**
 * The invariants of {@link TechnicalSpecification} hold independently of the mapper.
 */
class TechnicalSpecificationContractTest {

	private static final BlockedCriterion AC3_BLOCKED = new BlockedCriterion("AC-003", List.of("Q-2"), "Undecided.");

	@Test
	void acceptsACompleteSpecification() {
		var spec = spec(List.of(scenario("TC-001", "AC-001"), scenario("TC-002", "AC-002")), List.of(AC3_BLOCKED));

		assertThat(spec.isBlocked("AC-003")).isTrue();
		assertThat(spec.scenariosFor("AC-002")).extracting(TestScenario::id).containsExactly("TC-002");
	}

	@Test
	void rejectsUnknownCriteriaDuplicatesAndMissingCoverage() {
		assertThatThrownBy(() -> spec(
				List.of(scenario("TC-001", "AC-001"), scenario("TC-002", "AC-002"), scenario("TC-003", "AC-009")),
				List.of(AC3_BLOCKED)))
			.hasMessage("TC-003 refers to unknown AC-009");
		assertThatThrownBy(() -> spec(List.of(scenario("TC-001", "AC-001"), scenario("TC-001", "AC-002")),
				List.of(AC3_BLOCKED)))
			.hasMessage("duplicate id TC-001");
		assertThatThrownBy(() -> spec(List.of(scenario("TC-001", "AC-001")), List.of(AC3_BLOCKED)))
			.hasMessage("AC-002 has no test scenario and is not blocked");
	}

	@Test
	void keepsCriteriaWithOpenBusinessQuestionsBlockedAndTheirScenariosPending() {
		assertThatThrownBy(() -> spec(
				List.of(scenario("TC-001", "AC-001"), scenario("TC-002", "AC-002"), scenario("TC-003", "AC-003")),
				List.of()))
			.hasMessage("AC-003 depends on open questions but is not blocked by them");
		assertThatThrownBy(() -> spec(
				List.of(scenario("TC-001", "AC-001"), scenario("TC-002", "AC-002"), scenario("TC-003", "AC-003")),
				List.of(AC3_BLOCKED)))
			.hasMessage("TC-003 tests blocked AC-003 but is not pending on all blocking questions");
	}

	@Test
	void inheritsOpenQuestionsOfTheStoryAndBusinessRequirement() {
		var base = SPECIFICATION;
		var requirementOnQ2 = new BusinessRequirement("BR-002", "Points.",
				new Grounding(RequirementBasis.PROPOSED,
						List.of(), List.of(), List.of(), List.of("Q-2")));
		var specification = new RequirementSpecification(base.context(),
				List.of(base.businessRequirements().getFirst(), requirementOnQ2), base.userStories(),
				base.acceptanceCriteria(), base.scopeBoundaries(), base.assumptions(), base.clarificationQuestions(),
				base.unaddressedFactIds(), base.promptVersion());

		assertThat(specification.openQuestionsOf("AC-002")).containsExactly("Q-2");
		assertThatThrownBy(() -> new TechnicalSpecification(specification,
				List.of(scenario("TC-001", "AC-001"), scenario("TC-002", "AC-002")), List.of(AC3_BLOCKED), List.of(),
				List.of(), List.of(), "technical-qa/v1"))
			.hasMessage("AC-002 depends on open questions but is not blocked by them");
	}

	@Test
	void rejectsUnknownReferencesOfRisksAndEdgeCases() {
		List<TestScenario> scenarios = List.of(scenario("TC-001", "AC-001"), scenario("TC-002", "AC-002"));
		assertThatThrownBy(() -> new TechnicalSpecification(SPECIFICATION, scenarios, List.of(AC3_BLOCKED),
				List.of(new TechnicalRisk("TR-001", "D", TechnicalRisk.Severity.LOW, null, List.of(), List.of("TQ-001"))),
				List.of(), List.of(), "technical-qa/v1"))
			.hasMessage("TR-001 refers to unknown TQ-001");
		assertThatThrownBy(() -> new TechnicalSpecification(SPECIFICATION, scenarios, List.of(AC3_BLOCKED), List.of(),
				List.of(new EdgeCase("EC-001", "D", List.of(), List.of("TC-009"))), List.of(), "technical-qa/v1"))
			.hasMessage("EC-001 refers to unknown TC-009");
	}

	@Test
	void rejectsIdsOfExistingRequirements() {
		assertThatThrownBy(() -> new TestScenario("US-LOY-01", "AC-001", TestScenarioType.HAPPY_PATH, "T", "g", "w",
				"t", List.of()))
			.isInstanceOf(IllegalArgumentException.class);
	}

	private static TechnicalSpecification spec(List<TestScenario> scenarios, List<BlockedCriterion> blocked) {
		return new TechnicalSpecification(SPECIFICATION, scenarios, blocked, List.of(), List.of(), List.of(),
				"technical-qa/v1");
	}

	private static TestScenario scenario(String id, String criterionId) {
		return new TestScenario(id, criterionId, TestScenarioType.HAPPY_PATH, "Title", "given", "when", "then",
				List.of());
	}

}
