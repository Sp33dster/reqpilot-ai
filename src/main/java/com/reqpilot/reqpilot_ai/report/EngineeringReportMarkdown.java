package com.reqpilot.reqpilot_ai.report;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.EdgeCase;
import com.reqpilot.reqpilot_ai.agent.KnowledgeGap;
import com.reqpilot.reqpilot_ai.agent.QualityIssue;
import com.reqpilot.reqpilot_ai.agent.ReviewQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalRisk;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.AcceptanceCriterion;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.BusinessRequirement;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.Grounding;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.TestScenario;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.UserStory;
import com.reqpilot.reqpilot_ai.report.quality.Ratio;
import com.reqpilot.reqpilot_ai.report.quality.RequirementsTraceabilityMatrix;
import com.reqpilot.reqpilot_ai.report.quality.UnresolvedQuestion;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * Renders an {@link EngineeringReport} as a Markdown document for people. Pure formatting of the
 * report's content: nothing is added, everything shown comes from the report.
 *
 * <p>Generated and source texts are escaped for tables and inline use ({@code |}, line breaks,
 * {@code <}), so model output cannot break the layout or inject HTML into a Markdown viewer.
 */
public final class EngineeringReportMarkdown {

	public static final String MEDIA_TYPE = "text/markdown";

	private EngineeringReportMarkdown() {
	}

	public static String render(EngineeringReport report) {
		var md = new StringBuilder();
		header(md, report);
		summary(md, report);
		qualityGate(md, report);
		qualityReview(md, report);
		requirements(md, report);
		scope(md, report);
		testScenarios(md, report);
		openItems(md, report);
		risksAndEdgeCases(md, report);
		traceability(md, report);
		sources(md, report);
		return md.toString();
	}

	private static void header(StringBuilder md, EngineeringReport report) {
		md.append("# Engineering report (").append(report.status()).append(")\n\n");
		md.append("> ").append(text(report.statusNote())).append("\n\n");
		var project = report.sourceContext().project();
		long totalMs = report.stages().stream().mapToLong(EngineeringReport.Stage::durationMs).sum();
		md.append("| | |\n|---|---|\n");
		row(md, "Project", project.projectKey() + " (" + text(project.projectName()) + ")");
		row(md, "Feature area", project.featureAreaCode() + " (" + text(project.featureAreaName()) + ")");
		row(md, "Analysis", "`" + report.analysisId() + "` (execution " + report.executionStatus() + ")");
		row(md, "Started", report.startedAt().toString());
		row(md, "Stages", report.stages()
			.stream()
			.map(stage -> stage.stage() + " " + seconds(stage.durationMs()) + " (" + stage.promptVersion() + ")")
			.collect(Collectors.joining("<br>")) + "<br>**Total " + seconds(totalMs) + "**");
		md.append("\n**Feature brief:** ").append(text(report.request().featureBrief())).append("\n\n");
	}

	private static void summary(StringBuilder md, EngineeringReport report) {
		var generated = report.generatedRequirements();
		var tests = report.testSpecification();
		var open = report.openItems();
		var coverage = report.coverage();
		long pending = tests.testScenarios().stream().filter(TestScenario::pending).count();
		long highRisks = tests.technicalRisks()
			.stream()
			.filter(risk -> risk.severity() == TechnicalRisk.Severity.HIGH)
			.count();
		md.append("## Summary\n\n");
		md.append("- ").append(generated.businessRequirements().size()).append(" business requirements, ")
			.append(generated.userStories().size()).append(" user stories, ")
			.append(coverage.acceptanceCriteria()).append(" acceptance criteria\n");
		md.append("- Coverage: ").append(coverage.coveredByScenarios()).append(" covered, ")
			.append(coverage.blocked()).append(" blocked by open questions, ")
			.append(coverage.uncoveredCriterionIds().size()).append(" uncovered")
			.append(coverage.uncoveredCriterionIds().isEmpty() ? "" : " (" + ids(coverage.uncoveredCriterionIds()) + ")")
			.append('\n');
		md.append("- ").append(tests.testScenarios().size()).append(" test scenarios (").append(pending)
			.append(" pending a decision), ").append(tests.edgeCases().size()).append(" edge cases\n");
		md.append("- ").append(tests.technicalRisks().size()).append(" technical risks (").append(highRisks)
			.append(" high)\n");
		md.append("- Open: ").append(open.clarificationQuestions().size()).append(" business questions, ")
			.append(open.technicalQuestions().size()).append(" technical questions, ")
			.append(open.assumptions().size()).append(" assumptions, ")
			.append(open.knowledgeGaps().size()).append(" knowledge gaps\n");
		if (report.qualityReview().status() == EngineeringReport.ReviewStatus.UNAVAILABLE) {
			md.append("- Quality review: unavailable\n\n");
			return;
		}
		var review = report.qualityReview().summary();
		md.append("- Quality review: ").append(review.issues()).append(" issues (").append(review.critical())
			.append(" critical, ").append(review.major()).append(" major, ").append(review.minor()).append(" minor; ")
			.append(review.artifactDefects()).append(" artifact defects, ").append(review.businessClarifications())
			.append(" need a business decision)\n\n");
	}

	private static void qualityGate(StringBuilder md, EngineeringReport report) {
		var gate = report.qualityGate();
		md.append("## Quality gate (deterministic checks and review findings)\n\n");
		md.append("> ").append(text(gate.note())).append("\n\n");
		if (gate.issues().isEmpty()) {
			md.append("No issues.\n\n");
		}
		else {
			md.append("| Category | Code | Found by | Items | Issue |\n|---|---|---|---|---|\n");
			for (ValidationIssue issue : gate.issues()) {
				md.append("| ").append(issue.category()).append(" | ").append(issue.code()).append(" | ")
					.append(issue.origin() == ValidationIssue.Origin.DETERMINISTIC ? "Java" : "Quality Reviewer")
					.append(" | ").append(issue.artifactIds().isEmpty() ? "–" : ids(issue.artifactIds())).append(" | ")
					.append(cell(issue.message())).append(" |\n");
			}
			md.append('\n');
		}
		if (!gate.unresolvedQuestions().isEmpty()) {
			md.append("### Unresolved questions\n\n| ID | Kind | Blocking | Blocks criteria | Review findings |\n")
				.append("|---|---|---|---|---|\n");
			for (UnresolvedQuestion question : gate.unresolvedQuestions()) {
				md.append("| ").append(question.id()).append(" | ").append(question.kind()).append(" | ")
					.append(question.blocking() ? "**yes**" : "no").append(" | ")
					.append(question.blockedCriterionIds().isEmpty() ? "–" : ids(question.blockedCriterionIds()))
					.append(" | ").append(question.reviewIssueIds().isEmpty() ? "–" : ids(question.reviewIssueIds()))
					.append(" |\n");
			}
			md.append('\n');
		}
	}

	private static void traceability(StringBuilder md, EngineeringReport report) {
		var matrix = report.traceability();
		var metrics = matrix.metrics();
		md.append("## Traceability\n\n");
		md.append("- Acceptance criteria: ").append(metrics.acceptanceCriteria()).append('\n');
		md.append("- Linked to test scenarios (all criteria): ").append(ratio(metrics.linkedToTestScenarios()))
			.append('\n');
		md.append("- Blocked by open decisions: ").append(ratio(metrics.blockedByOpenDecisions())).append('\n');
		md.append("- Testable criteria covered: ").append(ratio(metrics.testableCoverage())).append('\n');
		md.append("- Confirmed facts with source references: ")
			.append(ratio(metrics.confirmedFactsWithSourceReferences())).append("\n\n");
		if (matrix.rows().isEmpty()) {
			return;
		}
		md.append("| Requirement | Story | Criterion | State | Scenarios | Blocking questions | Evidence | Review |\n")
			.append("|---|---|---|---|---|---|---|---|\n");
		for (RequirementsTraceabilityMatrix.Row row : matrix.rows()) {
			List<String> evidence = new ArrayList<>(row.factIds());
			evidence.addAll(row.sourceIds());
			md.append("| ").append(orDash(row.businessRequirementId())).append(" | ").append(orDash(row.userStoryId()))
				.append(" | ").append(row.acceptanceCriterionId()).append(" | ").append(row.state()).append(" | ")
				.append(row.testScenarioIds().isEmpty() ? "–" : ids(row.testScenarioIds()))
				.append(row.pendingTestScenarioIds().isEmpty() ? "" : " (pending " + ids(row.pendingTestScenarioIds()) + ")")
				.append(" | ").append(row.blockingQuestionIds().isEmpty() ? "–" : ids(row.blockingQuestionIds()))
				.append(" | ").append(evidence.isEmpty() ? "–" : ids(evidence)).append(" | ")
				.append(row.reviewIssueIds().isEmpty() ? "–" : ids(row.reviewIssueIds())).append(" |\n");
		}
		md.append('\n');
	}

	/** "2 of 3 (66.7 %)"; "0 of 0 (n/a)" when the share is not defined. */
	static String ratio(Ratio ratio) {
		return ratio.count() + " of " + ratio.total() + " ("
				+ (ratio.percent() == null ? "n/a" : ratio.percent().toPlainString() + " %") + ")";
	}

	private static String orDash(String value) {
		return value == null ? "–" : value;
	}

	private static void qualityReview(StringBuilder md, EngineeringReport report) {
		var review = report.qualityReview();
		md.append("## Quality review (AI assessment)\n\n");
		if (review.status() == EngineeringReport.ReviewStatus.UNAVAILABLE) {
			md.append("The quality review is unavailable: ").append(text(review.unavailableReason()))
				.append(". The generated content in this report was not reviewed.\n\n");
			review.violations().forEach(violation -> md.append("- ").append(text(violation)).append('\n'));
			if (!review.violations().isEmpty()) {
				md.append('\n');
			}
			return;
		}
		if (review.issues().isEmpty()) {
			md.append("The Quality Reviewer reported no issues.\n\n");
		}
		else {
			md.append("| ID | Severity | Kind | Dimension | Refers to | Issue | Recommended action |\n")
				.append("|---|---|---|---|---|---|---|\n");
			for (QualityIssue issue : review.issues()) {
				List<String> refs = new ArrayList<>(issue.affectedArtifactIds());
				issue.supportingSources().forEach(source -> refs.add("source " + source.sourceId()));
				issue.questionIds().forEach(question -> refs.add("question " + question));
				md.append("| ").append(issue.id()).append(" | ").append(issue.severity()).append(" | ")
					.append(issue.kind() == QualityIssue.Kind.ARTIFACT_DEFECT ? "defect" : "business decision")
					.append(" | ").append(issue.dimension()).append(" | ").append(ids(refs)).append(" | ")
					.append(cell(issue.explanation())).append(" | ").append(cell(issue.recommendedAction()))
					.append(" |\n");
			}
			md.append('\n');
		}
		list(md, "Unresolved questions raised by the review", review.unresolvedQuestions(),
				(ReviewQuestion question) -> "**" + question.id() + "** " + text(question.question()) + " _"
						+ text(question.rationale()) + "_" + idList(question.relatedArtifactIds()));
	}

	private static void requirements(StringBuilder md, EngineeringReport report) {
		var generated = report.generatedRequirements();
		md.append("## Requirements (generated)\n\n");
		for (BusinessRequirement requirement : generated.businessRequirements()) {
			md.append("### ").append(requirement.id()).append(" ").append(text(requirement.statement())).append("\n\n");
			md.append(grounding(requirement.grounding())).append("\n\n");
			for (UserStory story : generated.userStories()) {
				if (!story.businessRequirementId().equals(requirement.id())) {
					continue;
				}
				md.append("**").append(story.id()).append("** ").append(text(story.text())).append("  \n");
				md.append(grounding(story.grounding())).append("\n\n");
				List<AcceptanceCriterion> criteria = generated.acceptanceCriteria()
					.stream()
					.filter(criterion -> criterion.userStoryId().equals(story.id()))
					.toList();
				if (criteria.isEmpty()) {
					continue;
				}
				md.append("| AC | Criterion | Basis | Tests | Status |\n|---|---|---|---|---|\n");
				for (AcceptanceCriterion criterion : criteria) {
					String status = criterion.blockingQuestionIds().isEmpty()
							? (criterion.testScenarioIds().isEmpty() ? "**uncovered**" : "covered")
							: "**blocked by " + ids(criterion.blockingQuestionIds()) + "**";
					md.append("| ").append(criterion.id()).append(" | ").append(cell(criterion.text())).append(" | ")
						.append(criterion.grounding().basis()).append(" | ")
						.append(criterion.testScenarioIds().isEmpty() ? "–" : ids(criterion.testScenarioIds()))
						.append(" | ").append(status).append(" |\n");
				}
				md.append('\n');
			}
		}
	}

	private static void scope(StringBuilder md, EngineeringReport report) {
		var boundaries = report.generatedRequirements().scopeBoundaries();
		if (boundaries.isEmpty()) {
			return;
		}
		md.append("## Scope (generated)\n\n| Kind | Description | Basis |\n|---|---|---|\n");
		boundaries.forEach(scope -> md.append("| ").append(scope.kind()).append(" | ")
			.append(cell(scope.description())).append(" | ").append(scope.grounding().basis()).append(" |\n"));
		md.append('\n');
	}

	private static void testScenarios(StringBuilder md, EngineeringReport report) {
		List<TestScenario> scenarios = report.testSpecification().testScenarios();
		md.append("## Test scenarios (specified, not executed)\n\n");
		if (scenarios.isEmpty()) {
			md.append("None.\n\n");
			return;
		}
		md.append("| ID | AC | Type | Scenario | Expected result |\n|---|---|---|---|---|\n");
		for (TestScenario scenario : scenarios) {
			md.append("| ").append(scenario.id()).append(" | ").append(scenario.acceptanceCriterionId()).append(" | ")
				.append(scenario.type()).append(" | **").append(cell(scenario.title())).append("**<br>Given ")
				.append(cell(scenario.given())).append(",<br>when ").append(cell(scenario.when())).append(" | ")
				.append(cell(scenario.then()))
				.append(scenario.pending() ? "<br>*pending " + ids(scenario.pendingQuestionIds()) + "*" : "")
				.append(" |\n");
		}
		md.append('\n');
	}

	private static void openItems(StringBuilder md, EngineeringReport report) {
		var open = report.openItems();
		md.append("## Open items\n\n");
		list(md, "Business questions", open.clarificationQuestions(),
				(ClarificationQuestion question) -> "**" + question.id() + "** " + text(question.question()) + " _"
						+ text(question.rationale()) + "_" + sourceList(question.relatedSources()));
		list(md, "Technical questions", open.technicalQuestions(),
				(TechnicalQuestion question) -> "**" + question.id() + "** " + text(question.question()) + " _"
						+ text(question.rationale()) + "_" + idList(question.relatedCriterionIds()));
		list(md, "Blocked acceptance criteria", open.blockedCriteria(),
				(BlockedCriterion blocked) -> "**" + blocked.acceptanceCriterionId() + "** by "
						+ ids(blocked.questionIds()) + ": " + text(blocked.reason()));
		list(md, "Assumptions (not confirmed)", open.assumptions(),
				(Assumption assumption) -> "**" + assumption.id() + "** " + text(assumption.statement()) + " _"
						+ text(assumption.rationale()) + "_" + sourceList(assumption.basedOn()));
		list(md, "Knowledge gaps", open.knowledgeGaps(), (KnowledgeGap gap) -> "**" + gap.id() + "** "
				+ text(gap.description()) + sourceList(gap.relatedSources()));
		if (!open.unaddressedFactIds().isEmpty()) {
			md.append("### Confirmed facts no requirement uses\n\n").append(ids(open.unaddressedFactIds())).append("\n\n");
		}
	}

	private static void risksAndEdgeCases(StringBuilder md, EngineeringReport report) {
		var tests = report.testSpecification();
		md.append("## Technical risks (assessments)\n\n");
		if (tests.technicalRisks().isEmpty()) {
			md.append("None.\n\n");
		}
		else {
			md.append("| ID | Severity | Risk | Recommendation (non-binding) | Criteria |\n|---|---|---|---|---|\n");
			for (TechnicalRisk risk : tests.technicalRisks()) {
				md.append("| ").append(risk.id()).append(" | ").append(risk.severity()).append(" | ")
					.append(cell(risk.description())).append(" | ")
					.append(risk.recommendation() == null ? "–" : cell(risk.recommendation())).append(" | ")
					.append(risk.relatedCriterionIds().isEmpty() ? "–" : ids(risk.relatedCriterionIds())).append(" |\n");
			}
			md.append('\n');
		}
		list(md, "Edge cases", tests.edgeCases(), (EdgeCase edgeCase) -> "**" + edgeCase.id() + "** "
				+ text(edgeCase.description()) + idList(edgeCase.relatedCriterionIds())
				+ (edgeCase.scenarioIds().isEmpty() ? " – *no scenario*" : " – tested by " + ids(edgeCase.scenarioIds())));
	}

	private static void sources(StringBuilder md, EngineeringReport report) {
		var sources = report.sourceContext();
		md.append("## Sources\n\n");
		list(md, "Confirmed facts", sources.confirmedFacts(),
				(ConfirmedFact fact) -> "**" + fact.id() + "** " + text(fact.statement()) + sourceList(fact.sources()));
		int shown = sources.existingRequirements().size() + sources.additionalSources().size();
		md.append("### Existing requirements (").append(shown).append(" of ").append(sources.sourcesGivenToAgents())
			.append(" sources shown)\n\n");
		if (!sources.existingRequirements().isEmpty()) {
			md.append("| ID | Status | Requirement |\n|---|---|---|\n");
			sources.existingRequirements()
				.forEach(requirement -> md.append("| ").append(requirement.id()).append(" | ")
					.append(requirement.status()).append(" | ")
					.append(requirement.title() == null ? "" : "**" + cell(requirement.title()) + "**<br>")
					.append(cell(requirement.text())).append(" |\n"));
			md.append('\n');
		}
		sources.additionalSources()
			.forEach(source -> md.append("- **").append(source.id()).append("** (").append(source.type())
				.append(source.confirmed() ? ", confirmed" : ", unconfirmed").append(") ").append(text(source.text()))
				.append('\n'));
	}

	private static String grounding(Grounding grounding) {
		Map<String, List<String>> parts = new java.util.LinkedHashMap<>();
		parts.put("facts", grounding.factIds());
		parts.put("sources", grounding.sources().stream().map(SourceReference::sourceId).toList());
		parts.put("assumptions", grounding.assumptionIds());
		parts.put("open questions", grounding.questionIds());
		String details = parts.entrySet()
			.stream()
			.filter(entry -> !entry.getValue().isEmpty())
			.map(entry -> entry.getKey() + " " + ids(entry.getValue()))
			.collect(Collectors.joining(" · "));
		return "_" + grounding.basis() + (details.isEmpty() ? "" : " · " + details) + "_";
	}

	private static <T> void list(StringBuilder md, String title, List<T> items, Function<T, String> line) {
		if (items.isEmpty()) {
			return;
		}
		md.append("### ").append(title).append("\n\n");
		items.forEach(item -> md.append("- ").append(line.apply(item)).append('\n'));
		md.append('\n');
	}

	private static String sourceList(List<SourceReference> sources) {
		if (sources.isEmpty()) {
			return "";
		}
		return " (" + sources.stream()
			.map(source -> source.sourceId() + (source.excerpt() == null ? "" : ": \"" + text(source.excerpt()) + "\""))
			.collect(Collectors.joining("; ")) + ")";
	}

	private static String idList(List<String> ids) {
		return ids.isEmpty() ? "" : " (" + ids(ids) + ")";
	}

	private static String ids(List<String> ids) {
		return String.join(", ", ids);
	}

	private static void row(StringBuilder md, String label, String value) {
		md.append("| ").append(label).append(" | ").append(value).append(" |\n");
	}

	private static String seconds(long millis) {
		return String.format(java.util.Locale.ROOT, "%.1f s", millis / 1000.0);
	}

	/** Inline text: one line; {@code <} escaped, so no HTML tag can be opened. */
	static String text(String value) {
		return value.replace("<", "&lt;").replaceAll("\\s*\\R\\s*", " ").strip();
	}

	/** Table cell text: like {@link #text} and pipes escaped. */
	static String cell(String value) {
		return text(value).replace("|", "\\|");
	}

}
