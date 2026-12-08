package com.reqpilot.reqpilot_ai.agent.qa;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.EdgeCase;
import com.reqpilot.reqpilot_ai.agent.GeneratedAcceptanceCriterion;
import com.reqpilot.reqpilot_ai.agent.OutputChecks;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalRisk;
import com.reqpilot.reqpilot_ai.agent.TestScenario;
import com.reqpilot.reqpilot_ai.agent.TestScenarioType;
import org.jspecify.annotations.Nullable;

/**
 * Validates the raw model answer of the Technical &amp; QA Agent and maps it onto the typed
 * contract. Deterministic rules:
 *
 * <ul>
 * <li>Rejected (the whole answer fails): missing lists or fields; ids not matching
 * {@code TC-001}/{@code TR-001}/{@code EC-001}/{@code TQ-001}, duplicate or equal to an existing
 * requirement id; a scenario for an unknown acceptance criterion (criterion ids are never renamed
 * or regenerated); unknown question, criterion or scenario ids; an unknown scenario type or
 * severity; an acceptance criterion without scenario that is not blocked (missing coverage).</li>
 * <li>Derived in Java: every criterion that depends on open business questions (its own or those
 * of its story or business requirement, {@link RequirementSpecification#openQuestionsOf}) is
 * blocked by them; the model can block further criteria (with questions and a reason) but cannot
 * unblock these. Repeating an existing block only adds the questions it lists.</li>
 * <li>Corrected: a scenario of a blocked criterion always lists all blocking questions as
 * pending, so its expected result is never presented as decided.</li>
 * </ul>
 *
 * Violation messages name fields, indexes and validated ids only, never free model text.
 */
final class TechnicalQaOutputMapper {

	static final int MAX_ITEMS_PER_LIST = 100;

	static final String DERIVED_BLOCK_REASON = "The acceptance criterion depends on open business questions; "
			+ "its expected behaviour is not decided.";

	record Result(List<TestScenario> testScenarios, List<BlockedCriterion> blockedCriteria, List<TechnicalRisk> risks,
			List<EdgeCase> edgeCases, List<TechnicalQuestion> technicalQuestions, int pendingScenariosCorrected) {
	}

	sealed interface Mapping {

	}

	record Valid(Result result) implements Mapping {
	}

	record Invalid(List<String> violations) implements Mapping {
	}

	private final RequirementSpecification specification;

	private final Set<String> criterionIds;

	private final Set<String> questionIds = new HashSet<>();

	private final OutputChecks checks;

	private TechnicalQaOutputMapper(RequirementSpecification specification) {
		this.specification = specification;
		this.criterionIds = specification.acceptanceCriteria()
			.stream()
			.map(GeneratedAcceptanceCriterion::id)
			.collect(Collectors.toCollection(LinkedHashSet::new));
		specification.clarificationQuestions().stream().map(ClarificationQuestion::id).forEach(questionIds::add);
		Set<String> existingIds = specification.context()
			.sources()
			.stream()
			.map(ContextSource::id)
			.collect(Collectors.toSet());
		this.checks = new OutputChecks(MAX_ITEMS_PER_LIST, existingIds);
	}

	static Mapping map(TechnicalQaResponse response, RequirementSpecification specification) {
		return new TechnicalQaOutputMapper(specification).mapResponse(response);
	}

	private Mapping mapResponse(TechnicalQaResponse response) {
		var scenarioItems = checks.requireList(response.testScenarios(), "testScenarios");
		var riskItems = checks.requireList(response.technicalRisks(), "technicalRisks");
		var edgeCaseItems = checks.requireList(response.edgeCases(), "edgeCases");
		var blockedItems = checks.optionalList(response.blockedCriteria(), "blockedCriteria");
		var questionItems = checks.optionalList(response.technicalQuestions(), "technicalQuestions");

		List<TechnicalQuestion> technicalQuestions = mapQuestions(questionItems);
		Map<String, Blocking> blocking = mapBlocking(blockedItems);

		Set<String> scenarioIds = new LinkedHashSet<>();
		List<TestScenario> scenarios = new ArrayList<>();
		int corrected = 0;
		for (int i = 0; i < scenarioItems.size(); i++) {
			String path = "testScenarios[" + i + "]";
			var item = scenarioItems.get(i);
			if (!checks.requireItem(item, path)) {
				continue;
			}
			String id = checks.requireId(item.id(), TestScenario.ID_FORMAT, path, scenarioIds);
			String criterion = checks.requireParent(item.acceptanceCriterionId(), criterionIds,
					path + ".acceptanceCriterionId");
			TestScenarioType type = checks.parseEnum(TestScenarioType.class, item.type(), path + ".type");
			String title = checks.requireText(item.title(), path + ".title");
			String given = OutputChecks.stripKeyword(checks.requireText(item.given(), path + ".given"), "given ");
			String when = OutputChecks.stripKeyword(checks.requireText(item.when(), path + ".when"), "when ");
			String then = OutputChecks.stripKeyword(checks.requireText(item.then(), path + ".then"), "then ");
			List<String> pending = checks.knownIds(item.pendingQuestionIds(), questionIds,
					path + ".pendingQuestionIds");
			if (id == null || criterion == null || type == null || title == null || given == null || when == null
					|| then == null) {
				continue;
			}
			Blocking block = blocking.get(criterion);
			if (block != null && !Set.copyOf(pending).containsAll(block.questionIds())) {
				Set<String> merged = new LinkedHashSet<>(pending);
				merged.addAll(block.questionIds());
				pending = List.copyOf(merged);
				corrected++;
			}
			scenarios.add(new TestScenario(id, criterion, type, title, given, when, then, pending));
		}

		List<TechnicalRisk> risks = mapRisks(riskItems);
		List<EdgeCase> edgeCases = mapEdgeCases(edgeCaseItems, scenarioIds);

		Set<String> covered = scenarios.stream().map(TestScenario::acceptanceCriterionId).collect(Collectors.toSet());
		criterionIds.stream()
			.filter(id -> !covered.contains(id) && !blocking.containsKey(id))
			.forEach(id -> checks.add(id + " has no test scenario and is not blocked"));

		if (checks.hasViolations()) {
			return new Invalid(checks.violations());
		}
		List<BlockedCriterion> blockedCriteria = criterionIds.stream()
			.filter(blocking::containsKey)
			.map(id -> new BlockedCriterion(id, List.copyOf(blocking.get(id).questionIds()), blocking.get(id).reason()))
			.toList();
		return new Valid(new Result(scenarios, blockedCriteria, risks, edgeCases, technicalQuestions, corrected));
	}

	private List<TechnicalQuestion> mapQuestions(List<TechnicalQaResponse.Question> items) {
		Set<String> ids = new HashSet<>();
		List<TechnicalQuestion> questions = new ArrayList<>();
		for (int i = 0; i < items.size(); i++) {
			String path = "technicalQuestions[" + i + "]";
			var item = items.get(i);
			if (!checks.requireItem(item, path)) {
				continue;
			}
			String id = checks.requireId(item.id(), TechnicalQuestion.ID_FORMAT, path, ids);
			String question = checks.requireText(item.question(), path + ".question");
			String rationale = checks.requireText(item.rationale(), path + ".rationale");
			List<String> related = checks.knownIds(item.relatedCriterionIds(), criterionIds,
					path + ".relatedCriterionIds");
			if (id != null && question != null && rationale != null) {
				questions.add(new TechnicalQuestion(id, question, rationale, related));
				questionIds.add(id);
			}
		}
		return questions;
	}

	private record Blocking(List<String> questionIds, String reason) {

		Blocking {
			questionIds = List.copyOf(questionIds);
		}

		Blocking with(List<String> moreQuestionIds) {
			Set<String> merged = new LinkedHashSet<>(questionIds);
			merged.addAll(moreQuestionIds);
			return new Blocking(List.copyOf(merged), reason);
		}

	}

	/**
	 * Blocks derived from the specification first (open questions of the criterion, its story or
	 * its business requirement), then those added by the model. Repeating an existing block only
	 * adds the questions it lists.
	 */
	private Map<String, Blocking> mapBlocking(List<TechnicalQaResponse.BlockedCriterionItem> items) {
		Map<String, Blocking> blocking = new LinkedHashMap<>();
		for (String criterionId : criterionIds) {
			List<String> open = specification.openQuestionsOf(criterionId);
			if (!open.isEmpty()) {
				blocking.put(criterionId, new Blocking(open, DERIVED_BLOCK_REASON));
			}
		}
		for (int i = 0; i < items.size(); i++) {
			String path = "blockedCriteria[" + i + "]";
			var item = items.get(i);
			if (!checks.requireItem(item, path)) {
				continue;
			}
			int violationsBefore = checks.count();
			String criterion = checks.requireParent(item.acceptanceCriterionId(), criterionIds,
					path + ".acceptanceCriterionId");
			Blocking existing = criterion == null ? null : blocking.get(criterion);
			if (existing != null) {
				List<String> questions = checks.knownIds(item.questionIds(), questionIds, path + ".questionIds");
				blocking.put(criterion, existing.with(questions));
				continue;
			}
			String reason = checks.requireText(item.reason(), path + ".reason");
			if (item.questionIds() == null || item.questionIds().isEmpty()) {
				checks.add(path + ".questionIds is missing");
			}
			List<String> questions = checks.knownIds(item.questionIds(), questionIds, path + ".questionIds");
			if (checks.count() == violationsBefore) {
				blocking.put(criterion, new Blocking(questions, reason));
			}
		}
		return blocking;
	}

	private List<TechnicalRisk> mapRisks(List<TechnicalQaResponse.Risk> items) {
		Set<String> ids = new HashSet<>();
		List<TechnicalRisk> risks = new ArrayList<>();
		for (int i = 0; i < items.size(); i++) {
			String path = "technicalRisks[" + i + "]";
			var item = items.get(i);
			if (!checks.requireItem(item, path)) {
				continue;
			}
			String id = checks.requireId(item.id(), TechnicalRisk.ID_FORMAT, path, ids);
			String description = checks.requireText(item.description(), path + ".description");
			TechnicalRisk.Severity severity = checks.parseEnum(TechnicalRisk.Severity.class, item.severity(),
					path + ".severity");
			List<String> related = checks.knownIds(item.relatedCriterionIds(), criterionIds,
					path + ".relatedCriterionIds");
			List<String> questions = checks.knownIds(item.questionIds(), questionIds, path + ".questionIds");
			if (id != null && description != null && severity != null) {
				risks.add(new TechnicalRisk(id, description, severity, stripOptional(item.recommendation()), related,
						questions));
			}
		}
		return risks;
	}

	private List<EdgeCase> mapEdgeCases(List<TechnicalQaResponse.EdgeCaseItem> items, Set<String> scenarioIds) {
		Set<String> ids = new HashSet<>();
		List<EdgeCase> edgeCases = new ArrayList<>();
		for (int i = 0; i < items.size(); i++) {
			String path = "edgeCases[" + i + "]";
			var item = items.get(i);
			if (!checks.requireItem(item, path)) {
				continue;
			}
			String id = checks.requireId(item.id(), EdgeCase.ID_FORMAT, path, ids);
			String description = checks.requireText(item.description(), path + ".description");
			List<String> related = checks.knownIds(item.relatedCriterionIds(), criterionIds,
					path + ".relatedCriterionIds");
			List<String> scenarios = checks.knownIds(item.scenarioIds(), scenarioIds, path + ".scenarioIds");
			if (id != null && description != null) {
				edgeCases.add(new EdgeCase(id, description, related, scenarios));
			}
		}
		return edgeCases;
	}

	private static @Nullable String stripOptional(@Nullable String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}

}
