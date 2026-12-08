package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Output of the Technical &amp; QA Agent: test specifications and technical findings for the
 * acceptance criteria of a {@link RequirementSpecification}. Tests are specified, not executed.
 *
 * <p>Invariants enforced on construction (messages name ids only):
 * <ul>
 * <li>unique ids per item type, none equal to the id of an existing requirement;</li>
 * <li>every scenario refers to an acceptance criterion of the specification (ids are never
 * renamed or regenerated);</li>
 * <li>coverage: every acceptance criterion has a scenario or is blocked;</li>
 * <li>every criterion that depends on an open business question (its own or one of its story or
 * business requirement) is blocked by it, and every scenario of a blocked criterion is pending on
 * all blocking questions (its expected result is not invented);</li>
 * <li>all criterion, scenario and question ids cited exist.</li>
 * </ul>
 * Risks and their recommendations are assessments: they never become business requirements.
 *
 * @param specification the input specification, unchanged (contains the {@link RequirementContext})
 * @param blockedCriteria criteria whose expected behaviour depends on open questions, in
 * specification order
 */
public record TechnicalSpecification(RequirementSpecification specification, List<TestScenario> testScenarios,
		List<BlockedCriterion> blockedCriteria, List<TechnicalRisk> risks, List<EdgeCase> edgeCases,
		List<TechnicalQuestion> technicalQuestions, String promptVersion) {

	public TechnicalSpecification {
		Objects.requireNonNull(specification, "specification must not be null");
		requireText(promptVersion, "promptVersion");
		testScenarios = List.copyOf(testScenarios);
		blockedCriteria = List.copyOf(blockedCriteria);
		risks = List.copyOf(risks);
		edgeCases = List.copyOf(edgeCases);
		technicalQuestions = List.copyOf(technicalQuestions);

		Set<String> scenarioIds = uniqueIds(testScenarios.stream().map(TestScenario::id));
		uniqueIds(risks.stream().map(TechnicalRisk::id));
		uniqueIds(edgeCases.stream().map(EdgeCase::id));
		Set<String> technicalQuestionIds = uniqueIds(technicalQuestions.stream().map(TechnicalQuestion::id));
		uniqueIds(blockedCriteria.stream().map(BlockedCriterion::acceptanceCriterionId));
		Set<String> existingIds = specification.context()
			.sources()
			.stream()
			.map(ContextSource::id)
			.collect(Collectors.toSet());
		Stream.of(testScenarios.stream().map(TestScenario::id), risks.stream().map(TechnicalRisk::id),
				edgeCases.stream().map(EdgeCase::id), technicalQuestions.stream().map(TechnicalQuestion::id))
			.flatMap(Function.identity())
			.forEach(id -> require(!existingIds.contains(id), id + " collides with an existing requirement id"));

		Map<String, GeneratedAcceptanceCriterion> criteria = specification.acceptanceCriteria()
			.stream()
			.collect(Collectors.toMap(GeneratedAcceptanceCriterion::id, Function.identity()));
		Set<String> questionIds = new HashSet<>(technicalQuestionIds);
		specification.clarificationQuestions().forEach(question -> questionIds.add(question.id()));

		Map<String, BlockedCriterion> blocked = blockedCriteria.stream()
			.collect(Collectors.toMap(BlockedCriterion::acceptanceCriterionId, Function.identity()));
		for (BlockedCriterion criterion : blockedCriteria) {
			require(criteria.containsKey(criterion.acceptanceCriterionId()),
					"blocked " + criterion.acceptanceCriterionId() + " is not an acceptance criterion");
			requireKnown(criterion.questionIds(), questionIds, "blocked " + criterion.acceptanceCriterionId());
		}
		for (GeneratedAcceptanceCriterion criterion : specification.acceptanceCriteria()) {
			List<String> open = specification.openQuestionsOf(criterion.id());
			if (!open.isEmpty()) {
				require(blocked.containsKey(criterion.id())
						&& Set.copyOf(blocked.get(criterion.id()).questionIds()).containsAll(open),
						criterion.id() + " depends on open questions but is not blocked by them");
			}
		}

		Set<String> covered = new HashSet<>();
		for (TestScenario scenario : testScenarios) {
			require(criteria.containsKey(scenario.acceptanceCriterionId()),
					scenario.id() + " refers to unknown " + scenario.acceptanceCriterionId());
			requireKnown(scenario.pendingQuestionIds(), questionIds, scenario.id());
			BlockedCriterion block = blocked.get(scenario.acceptanceCriterionId());
			require(block == null || Set.copyOf(scenario.pendingQuestionIds()).containsAll(block.questionIds()),
					scenario.id() + " tests blocked " + scenario.acceptanceCriterionId()
							+ " but is not pending on all blocking questions");
			covered.add(scenario.acceptanceCriterionId());
		}
		for (String criterionId : criteria.keySet()) {
			require(covered.contains(criterionId) || blocked.containsKey(criterionId),
					criterionId + " has no test scenario and is not blocked");
		}

		for (TechnicalRisk risk : risks) {
			requireKnown(risk.relatedCriterionIds(), criteria.keySet(), risk.id());
			requireKnown(risk.questionIds(), questionIds, risk.id());
		}
		for (EdgeCase edgeCase : edgeCases) {
			requireKnown(edgeCase.relatedCriterionIds(), criteria.keySet(), edgeCase.id());
			requireKnown(edgeCase.scenarioIds(), scenarioIds, edgeCase.id());
		}
		for (TechnicalQuestion question : technicalQuestions) {
			requireKnown(question.relatedCriterionIds(), criteria.keySet(), question.id());
		}
	}

	/** Scenarios verifying the given acceptance criterion, in specification order. */
	public List<TestScenario> scenariosFor(String acceptanceCriterionId) {
		return testScenarios.stream()
			.filter(scenario -> scenario.acceptanceCriterionId().equals(acceptanceCriterionId))
			.toList();
	}

	public boolean isBlocked(String acceptanceCriterionId) {
		return blockedCriteria.stream()
			.anyMatch(criterion -> criterion.acceptanceCriterionId().equals(acceptanceCriterionId));
	}

	private static void requireKnown(List<String> ids, Set<String> known, String owner) {
		ids.forEach(id -> require(known.contains(id), owner + " refers to unknown " + id));
	}

	private static Set<String> uniqueIds(Stream<String> ids) {
		Set<String> unique = new HashSet<>();
		ids.forEach(id -> require(unique.add(id), "duplicate id " + id));
		return unique;
	}

	private static void require(boolean condition, String message) {
		if (!condition) {
			throw new IllegalArgumentException(message);
		}
	}

}
