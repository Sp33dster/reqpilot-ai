package com.reqpilot.reqpilot_ai.report.quality;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.AcceptanceCriterion;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.BusinessRequirement;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.Grounding;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.TestScenario;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.UserStory;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

/**
 * Requirements traceability matrix: one row per acceptance criterion, in specification order,
 * tracing business requirement → user story → acceptance criterion → test scenarios, the evidence
 * along the chain and the open questions and review findings that concern it. Blocked and
 * uncovered criteria are rows like any other: nothing is left out of the matrix or the metrics.
 * Computed by Java from the report content only, so it is reproducible.
 */
public record RequirementsTraceabilityMatrix(List<Row> rows, Metrics metrics) {

	public RequirementsTraceabilityMatrix {
		rows = List.copyOf(rows);
		Objects.requireNonNull(metrics, "metrics must not be null");
	}

	/**
	 * @param businessRequirementId {@code null} if the story or its requirement does not exist
	 * @param userStoryId {@code null} if the story does not exist
	 * @param state {@code COVERED}: testable with scenarios; {@code BLOCKED}: waits for answers to
	 * {@code blockingQuestionIds}; {@code UNCOVERED}: testable without scenario
	 * @param testScenarioIds all scenarios of the criterion, pending ones included
	 * @param pendingTestScenarioIds scenarios whose expected result waits for an open question
	 * @param factIds confirmed facts cited by the criterion, its story or its requirement
	 * @param sourceIds sources cited along the chain (existence checked, not semantic support)
	 * @param reviewIssueIds Quality Reviewer findings on the criterion, its story, its requirement or
	 * its scenarios
	 */
	public record Row(@Nullable String businessRequirementId, @Nullable String userStoryId,
			String acceptanceCriterionId, CriterionState state, List<String> testScenarioIds,
			List<String> pendingTestScenarioIds, List<String> blockingQuestionIds, List<String> factIds,
			List<String> sourceIds, List<String> reviewIssueIds) {
	}

	public enum CriterionState {

		COVERED, BLOCKED, UNCOVERED

	}

	/**
	 * Traceability metrics. Every {@link Ratio} has {@code percent == null} when its total is 0 (not
	 * applicable), e.g. testable coverage when every criterion is blocked.
	 *
	 * @param acceptanceCriteria all criteria, blocked ones included
	 * @param linkedToTestScenarios criteria with at least one scenario (pending ones count) of all
	 * criteria: the overall test linkage
	 * @param blockedByOpenDecisions criteria blocked by open questions of all criteria
	 * @param testableCoverage testable (not blocked) criteria with a scenario of all testable criteria
	 * @param confirmedFactsWithSourceReferences confirmed facts citing at least one existing confirmed
	 * source of all confirmed facts
	 */
	public record Metrics(int acceptanceCriteria, Ratio linkedToTestScenarios, Ratio blockedByOpenDecisions,
			Ratio testableCoverage, Ratio confirmedFactsWithSourceReferences) {
	}

	public static RequirementsTraceabilityMatrix of(ReportContent content) {
		var generated = content.generatedRequirements();
		Map<String, UserStory> stories = generated.userStories()
			.stream()
			.filter(story -> story.id() != null)
			.collect(Collectors.toMap(UserStory::id, Function.identity(), (first, second) -> first));
		Map<String, BusinessRequirement> requirements = generated.businessRequirements()
			.stream()
			.filter(requirement -> requirement.id() != null)
			.collect(Collectors.toMap(BusinessRequirement::id, Function.identity(), (first, second) -> first));
		Map<String, BlockedCriterion> blocked = content.openItems()
			.blockedCriteria()
			.stream()
			.collect(Collectors.toMap(BlockedCriterion::acceptanceCriterionId, Function.identity(),
					(first, second) -> first));
		List<TestScenario> scenarios = content.testSpecification().testScenarios();
		List<QualityIssue> reviewIssues = content.qualityReview().issues();

		List<Row> rows = new ArrayList<>();
		for (AcceptanceCriterion criterion : generated.acceptanceCriteria()) {
			if (criterion.id() == null) {
				continue;
			}
			UserStory story = criterion.userStoryId() == null ? null : stories.get(criterion.userStoryId());
			BusinessRequirement requirement = story == null || story.businessRequirementId() == null ? null
					: requirements.get(story.businessRequirementId());
			List<TestScenario> tests = scenarios.stream()
				.filter(scenario -> criterion.id().equals(scenario.acceptanceCriterionId()))
				.toList();
			BlockedCriterion block = blocked.get(criterion.id());
			CriterionState state = block != null ? CriterionState.BLOCKED
					: tests.isEmpty() ? CriterionState.UNCOVERED : CriterionState.COVERED;
			List<Grounding> chain = Stream.of(criterion.grounding(), story == null ? null : story.grounding(),
					requirement == null ? null : requirement.grounding())
				.filter(Objects::nonNull)
				.toList();
			Set<String> traced = new LinkedHashSet<>();
			traced.add(criterion.id());
			if (story != null) {
				traced.add(story.id());
			}
			if (requirement != null) {
				traced.add(requirement.id());
			}
			tests.forEach(scenario -> traced.add(scenario.id()));
			rows.add(new Row(requirement == null ? null : requirement.id(), story == null ? null : story.id(),
					criterion.id(), state, tests.stream().map(TestScenario::id).toList(),
					tests.stream().filter(TestScenario::pending).map(TestScenario::id).toList(),
					block == null ? List.of() : block.questionIds(),
					distinct(chain.stream().flatMap(grounding -> grounding.factIds().stream())),
					distinct(chain.stream()
						.flatMap(grounding -> grounding.sources().stream())
						.map(SourceReference::sourceId)),
					reviewIssues.stream()
						.filter(issue -> issue.affectedArtifactIds().stream().anyMatch(traced::contains))
						.map(QualityIssue::id)
						.toList()));
		}
		return new RequirementsTraceabilityMatrix(rows, metrics(rows, content));
	}

	private static Metrics metrics(List<Row> rows, ReportContent content) {
		long total = rows.size();
		long linked = rows.stream().filter(row -> !row.testScenarioIds().isEmpty()).count();
		long blocked = rows.stream().filter(row -> row.state() == CriterionState.BLOCKED).count();
		long covered = rows.stream().filter(row -> row.state() == CriterionState.COVERED).count();
		Set<String> confirmedSources = Stream
			.concat(content.sourceContext()
				.existingRequirements()
				.stream()
				.filter(source -> "CONFIRMED".equals(source.status()))
				.map(EngineeringReport.ExistingRequirement::id),
					content.sourceContext()
						.additionalSources()
						.stream()
						.filter(EngineeringReport.AdditionalSource::confirmed)
						.map(EngineeringReport.AdditionalSource::id))
			.collect(Collectors.toSet());
		List<ConfirmedFact> facts = content.sourceContext().confirmedFacts();
		long factsWithSources = facts.stream()
			.filter(fact -> fact.sources().stream().anyMatch(source -> confirmedSources.contains(source.sourceId())))
			.count();
		return new Metrics(Math.toIntExact(total), Ratio.of(linked, total), Ratio.of(blocked, total),
				Ratio.of(covered, total - blocked), Ratio.of(factsWithSources, facts.size()));
	}

	private static List<String> distinct(Stream<String> ids) {
		return List.copyOf(ids.collect(Collectors.toCollection(LinkedHashSet::new)));
	}

}
