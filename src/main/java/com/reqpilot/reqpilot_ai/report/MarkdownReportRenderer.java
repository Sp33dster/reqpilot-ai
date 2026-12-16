package com.reqpilot.reqpilot_ai.report;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
import org.jspecify.annotations.Nullable;

/**
 * Renders an {@link EngineeringReport} as Markdown, deterministically and in Java: the same
 * report always gives the same document, and nothing is added that the JSON report does not
 * contain (no LLM call). The JSON report stays the canonical representation.
 *
 * <p>Every item has a stable anchor derived from its id ({@code AC-001 → #ac-001}, sources
 * {@code US-LOY-01 → #source-us-loy-01}); every reference to an item shown in the document is a
 * link to it, so requirements, criteria, scenarios, questions and sources can be traced in both
 * directions. References to sources not shown (summary detail) stay plain text: no link is broken.
 *
 * <p>Generated and source texts are escaped ({@code &}, {@code <}, line breaks and the characters of
 * links, images, code spans, emphasis and table cells), so model output cannot break the layout,
 * inject HTML, or create clickable links or auto-loading images in a Markdown viewer. Bare URLs
 * stay text, but some renderers (GitHub) still autolink them.
 */
public final class MarkdownReportRenderer {

	public static final String MEDIA_TYPE = "text/markdown";

	private static final String SOURCE_PREFIX = "source-";

	private final EngineeringReport report;

	private final StringBuilder md = new StringBuilder();

	/** Ids of items that have an anchor in this document. */
	private final Set<String> anchoredItems = new HashSet<>();

	private final Set<String> anchoredSources = new HashSet<>();

	private final Map<String, UnresolvedQuestion> questions = new LinkedHashMap<>();

	private MarkdownReportRenderer(EngineeringReport report) {
		this.report = report;
		var generated = report.generatedRequirements();
		var tests = report.testSpecification();
		var open = report.openItems();
		Stream.of(report.sourceContext().confirmedFacts().stream().map(ConfirmedFact::id),
				generated.businessRequirements().stream().map(BusinessRequirement::id),
				generated.userStories().stream().map(UserStory::id),
				generated.acceptanceCriteria().stream().map(AcceptanceCriterion::id),
				tests.testScenarios().stream().map(TestScenario::id), tests.technicalRisks().stream().map(TechnicalRisk::id),
				tests.edgeCases().stream().map(EdgeCase::id),
				open.clarificationQuestions().stream().map(ClarificationQuestion::id),
				open.technicalQuestions().stream().map(TechnicalQuestion::id),
				open.assumptions().stream().map(Assumption::id), open.knowledgeGaps().stream().map(KnowledgeGap::id),
				report.qualityReview().issues().stream().map(QualityIssue::id),
				report.qualityReview().unresolvedQuestions().stream().map(ReviewQuestion::id))
			.flatMap(Function.identity())
			.forEach(anchoredItems::add);
		report.sourceContext().existingRequirements().forEach(source -> anchoredSources.add(source.id()));
		report.sourceContext().additionalSources().forEach(source -> anchoredSources.add(source.id()));
		report.qualityGate().unresolvedQuestions().forEach(question -> questions.put(question.id(), question));
	}

	public static String render(EngineeringReport report) {
		return new MarkdownReportRenderer(report).document();
	}

	private String document() {
		title();
		executiveSummary();
		featureBrief();
		existingContext();
		confirmedFacts();
		businessRequirements();
		userStories();
		acceptanceCriteria();
		testScenarios();
		traceabilityMatrix();
		clarificationQuestions();
		assumptions();
		technicalRisks();
		qualityReview();
		reportStatus();
		return md.toString();
	}

	private void title() {
		var request = report.request();
		md.append("# Engineering report: ").append(cell(request.projectId())).append(" / ")
			.append(cell(request.featureArea())).append("\n\n");
		md.append("| | |\n|---|---|\n");
		row("Analysis", "`" + report.analysisId() + "`");
		row("Report status", "**" + report.status() + "** ([details](#report-status))");
		row("Execution", report.executionStatus().name());
		row("Started", report.startedAt().toString());
		row("Finished", report.finishedAt().toString());
		md.append('\n');
	}

	private void executiveSummary() {
		var generated = report.generatedRequirements();
		var tests = report.testSpecification();
		var metrics = report.traceability().metrics();
		long blockingQuestions = questions.values().stream().filter(UnresolvedQuestion::blocking).count();
		heading("executive-summary", "Executive Summary");
		md.append("- **Status: ").append(report.status()).append("**. ").append(text(report.statusNote())).append('\n');
		md.append("- Generated: ").append(generated.businessRequirements().size()).append(" business requirements, ")
			.append(generated.userStories().size()).append(" user stories, ").append(metrics.acceptanceCriteria())
			.append(" acceptance criteria, ").append(tests.testScenarios().size()).append(" test scenarios, ")
			.append(tests.technicalRisks().size()).append(" technical risks\n");
		md.append("- Acceptance criteria linked to test scenarios: ").append(ratio(metrics.linkedToTestScenarios()))
			.append("; testable criteria covered: ").append(ratio(metrics.testableCoverage()))
			.append("; blocked by open decisions: ").append(ratio(metrics.blockedByOpenDecisions())).append('\n');
		md.append("- Unresolved questions: ").append(questions.size()).append(" (").append(blockingQuestions)
			.append(" blocking); assumptions: ").append(report.openItems().assumptions().size()).append('\n');
		md.append("- Quality gate: ").append(report.qualityGate().issues().size()).append(" issues");
		Map<ValidationIssue.Category, Long> categories = report.qualityGate()
			.issues()
			.stream()
			.collect(Collectors.groupingBy(ValidationIssue::category, LinkedHashMap::new, Collectors.counting()));
		if (!categories.isEmpty()) {
			md.append(" (").append(categories.entrySet()
				.stream()
				.map(entry -> entry.getValue() + " " + entry.getKey())
				.collect(Collectors.joining(", "))).append(')');
		}
		md.append('\n');
		var review = report.qualityReview();
		md.append("- Quality review: ").append(review.status() == EngineeringReport.ReviewStatus.COMPLETED
				? review.summary().issues() + " findings (" + review.summary().critical() + " critical, "
						+ review.summary().major() + " major, " + review.summary().minor() + " minor)"
				: "unavailable").append('\n');
		md.append("- Generated items are proposals, not confirmed requirements. Human review and approval are "
				+ "required for every status.\n\n");
	}

	private void featureBrief() {
		heading("original-feature-brief", "Original Feature Brief");
		report.request()
			.featureBrief()
			.strip()
			.lines()
			.forEach(line -> md.append("> ").append(quotedLine(line)).append('\n'));
		md.append('\n');
	}

	private void existingContext() {
		var sources = report.sourceContext();
		var project = sources.project();
		heading("existing-context", "Existing Context");
		md.append("Project **").append(cell(project.projectKey())).append("** (").append(text(project.projectName()))
			.append("), feature area **").append(cell(project.featureAreaCode())).append("** (")
			.append(text(project.featureAreaName())).append("). ");
		int shown = sources.existingRequirements().size() + sources.additionalSources().size();
		md.append(shown).append(" of ").append(sources.sourcesGivenToAgents())
			.append(" sources given to the agents are shown.\n\n");
		if (!sources.existingRequirements().isEmpty()) {
			md.append("### Existing requirements\n\n| ID | Type | Status | Part of | Requirement |\n|---|---|---|---|---|\n");
			sources.existingRequirements()
				.forEach(requirement -> md.append("| ").append(sourceAnchor(requirement.id())).append(cell(requirement.id()))
					.append(" | ").append(requirement.type()).append(" | ").append(requirement.status()).append(" | ")
					.append(requirement.partOf() == null ? "–" : sourceLink(requirement.partOf())).append(" | ")
					.append(requirement.title() == null ? "" : "**" + cell(requirement.title()) + "**<br>")
					.append(cell(requirement.text())).append(" |\n"));
			md.append('\n');
		}
		if (!sources.additionalSources().isEmpty()) {
			md.append("### Documents\n\n");
			sources.additionalSources()
				.forEach(source -> md.append("- ").append(sourceAnchor(source.id())).append("**").append(cell(source.id()))
					.append("** (").append(source.type()).append(source.confirmed() ? ", confirmed" : ", unconfirmed")
					.append(source.title() == null ? "" : ", " + text(source.title())).append(") ")
					.append(text(source.text())).append('\n'));
			md.append('\n');
		}
	}

	private void confirmedFacts() {
		heading("confirmed-facts-and-sources", "Confirmed Facts and Sources");
		var facts = report.sourceContext().confirmedFacts();
		if (facts.isEmpty()) {
			md.append("None.\n\n");
			return;
		}
		md.append("| ID | Fact | Sources (verbatim excerpts) |\n|---|---|---|\n");
		for (ConfirmedFact fact : facts) {
			md.append("| ").append(anchor(fact.id())).append(cell(fact.id())).append(" | ").append(cell(fact.statement()))
				.append(" | ").append(sources(fact.sources())).append(" |\n");
		}
		md.append('\n');
	}

	private void businessRequirements() {
		var generated = report.generatedRequirements();
		heading("business-requirements", "Business Requirements");
		if (generated.businessRequirements().isEmpty()) {
			md.append("None.\n\n");
		}
		for (BusinessRequirement requirement : generated.businessRequirements()) {
			md.append("### ").append(anchor(requirement.id())).append(cell(requirement.id())).append("\n\n");
			md.append(text(requirement.statement())).append("\n\n");
			md.append("- Basis: ").append(grounding(requirement.grounding())).append('\n');
			md.append("- User stories: ").append(links(generated.userStories()
				.stream()
				.filter(story -> requirement.id().equals(story.businessRequirementId()))
				.map(UserStory::id)
				.toList())).append("\n\n");
		}
		var scope = generated.scopeBoundaries();
		if (!scope.isEmpty()) {
			md.append("### Scope\n\n| Kind | Description | Basis |\n|---|---|---|\n");
			scope.forEach(boundary -> md.append("| ").append(boundary.kind()).append(" | ")
				.append(cell(boundary.description())).append(" | ").append(grounding(boundary.grounding())).append(" |\n"));
			md.append('\n');
		}
	}

	private void userStories() {
		var generated = report.generatedRequirements();
		heading("user-stories", "User Stories");
		if (generated.userStories().isEmpty()) {
			md.append("None.\n\n");
		}
		for (UserStory story : generated.userStories()) {
			md.append("### ").append(anchor(story.id())).append(cell(story.id())).append("\n\n");
			md.append(text(story.text())).append("\n\n");
			md.append("- Business requirement: ").append(link(story.businessRequirementId())).append('\n');
			md.append("- Basis: ").append(grounding(story.grounding())).append('\n');
			md.append("- Acceptance criteria: ").append(links(generated.acceptanceCriteria()
				.stream()
				.filter(criterion -> story.id().equals(criterion.userStoryId()))
				.map(AcceptanceCriterion::id)
				.toList())).append("\n\n");
		}
	}

	private void acceptanceCriteria() {
		var criteria = report.generatedRequirements().acceptanceCriteria();
		heading("acceptance-criteria", "Acceptance Criteria");
		if (criteria.isEmpty()) {
			md.append("None.\n\n");
			return;
		}
		md.append("| ID | Story | Criterion | Basis | Test scenarios | Status |\n|---|---|---|---|---|---|\n");
		for (AcceptanceCriterion criterion : criteria) {
			String status = !criterion.blockingQuestionIds().isEmpty()
					? "**blocked** by " + links(criterion.blockingQuestionIds())
					: criterion.testScenarioIds().isEmpty() ? "**uncovered**" : "covered";
			md.append("| ").append(anchor(criterion.id())).append(cell(criterion.id())).append(" | ")
				.append(link(criterion.userStoryId())).append(" | ").append(cell(criterion.text()))
				.append("<br>**Given** ").append(cell(criterion.given())).append("<br>**When** ")
				.append(cell(criterion.when())).append("<br>**Then** ").append(cell(criterion.then())).append(" | ")
				.append(grounding(criterion.grounding())).append(" | ").append(links(criterion.testScenarioIds()))
				.append(" | ").append(status).append(" |\n");
		}
		md.append('\n');
	}

	private void testScenarios() {
		var scenarios = report.testSpecification().testScenarios();
		heading("test-scenarios", "Test Scenarios");
		md.append("Specified, not executed.\n\n");
		if (scenarios.isEmpty()) {
			md.append("None.\n\n");
			return;
		}
		md.append("| ID | Acceptance criterion | Type | Scenario | Expected result |\n|---|---|---|---|---|\n");
		for (TestScenario scenario : scenarios) {
			md.append("| ").append(anchor(scenario.id())).append(cell(scenario.id())).append(" | ")
				.append(link(scenario.acceptanceCriterionId())).append(" | ").append(cell(scenario.type()))
				.append(" | **").append(cell(scenario.title())).append("**<br>**Given** ").append(cell(scenario.given()))
				.append("<br>**When** ").append(cell(scenario.when())).append(" | ").append(cell(scenario.then()))
				.append(scenario.pending() ? "<br>*pending " + links(scenario.pendingQuestionIds()) + "*" : "")
				.append(" |\n");
		}
		md.append('\n');
	}

	private void traceabilityMatrix() {
		var matrix = report.traceability();
		var metrics = matrix.metrics();
		heading("requirements-traceability-matrix", "Requirements Traceability Matrix");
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
		md.append("| Business requirement | User story | Acceptance criterion | State | Test scenarios | Blocking questions | Evidence | Review findings |\n")
			.append("|---|---|---|---|---|---|---|---|\n");
		for (RequirementsTraceabilityMatrix.Row row : matrix.rows()) {
			md.append("| ").append(link(row.businessRequirementId())).append(" | ").append(link(row.userStoryId()))
				.append(" | ").append(link(row.acceptanceCriterionId())).append(" | ").append(row.state()).append(" | ")
				.append(links(row.testScenarioIds()))
				.append(row.pendingTestScenarioIds().isEmpty() ? ""
						: " (pending " + links(row.pendingTestScenarioIds()) + ")")
				.append(" | ").append(links(row.blockingQuestionIds())).append(" | ")
				.append(evidence(row.factIds(), row.sourceIds())).append(" | ").append(links(row.reviewIssueIds()))
				.append(" |\n");
		}
		md.append('\n');
	}

	private void clarificationQuestions() {
		var open = report.openItems();
		heading("clarification-questions", "Clarification Questions");
		md.append("Unresolved: ").append(questions.size()).append(", blocking: ")
			.append(questions.values().stream().filter(UnresolvedQuestion::blocking).count()).append(".\n\n");
		list("Business questions", open.clarificationQuestions(),
				question -> anchor(question.id()) + "**" + cell(question.id()) + "** " + text(question.question())
						+ " _" + text(question.rationale()) + "_" + blocking(question.id())
						+ sourceSuffix(question.relatedSources()));
		list("Technical questions", open.technicalQuestions(),
				question -> anchor(question.id()) + "**" + cell(question.id()) + "** " + text(question.question())
						+ " _" + text(question.rationale()) + "_" + blocking(question.id())
						+ suffix("criteria", question.relatedCriterionIds()));
		list("Questions raised by the Quality Reviewer", report.qualityReview().unresolvedQuestions(),
				question -> anchor(question.id()) + "**" + cell(question.id()) + "** " + text(question.question())
						+ " _" + text(question.rationale()) + "_" + blocking(question.id())
						+ suffix("concerns", question.relatedArtifactIds()));
		list("Blocked acceptance criteria", open.blockedCriteria(),
				(BlockedCriterion blocked) -> link(blocked.acceptanceCriterionId()) + " blocked by "
						+ links(blocked.questionIds()) + ": " + text(blocked.reason()));
		if (questions.isEmpty()) {
			md.append("None.\n\n");
		}
	}

	private void assumptions() {
		var open = report.openItems();
		heading("assumptions", "Assumptions");
		md.append("Not confirmed by any source; to be confirmed or rejected by the business.\n\n");
		if (open.assumptions().isEmpty()) {
			md.append("None.\n\n");
		}
		else {
			open.assumptions()
				.forEach(assumption -> md.append("- ").append(anchor(assumption.id())).append("**")
					.append(cell(assumption.id())).append("** ").append(text(assumption.statement())).append(" _")
					.append(text(assumption.rationale())).append('_').append(sourceSuffix(assumption.basedOn()))
					.append('\n'));
			md.append('\n');
		}
		list("Knowledge gaps", open.knowledgeGaps(), gap -> anchor(gap.id()) + "**" + cell(gap.id()) + "** "
				+ text(gap.description()) + sourceSuffix(gap.relatedSources()));
		if (!open.unaddressedFactIds().isEmpty()) {
			md.append("### Confirmed facts no requirement uses\n\n").append(links(open.unaddressedFactIds()))
				.append("\n\n");
		}
	}

	private void technicalRisks() {
		var tests = report.testSpecification();
		heading("technical-risks", "Technical Risks");
		if (tests.technicalRisks().isEmpty()) {
			md.append("None.\n\n");
		}
		else {
			md.append("| ID | Severity | Risk | Recommendation (non-binding) | Criteria | Questions |\n")
				.append("|---|---|---|---|---|---|\n");
			for (TechnicalRisk risk : tests.technicalRisks()) {
				md.append("| ").append(anchor(risk.id())).append(cell(risk.id())).append(" | ").append(risk.severity())
					.append(" | ").append(cell(risk.description())).append(" | ")
					.append(risk.recommendation() == null ? "–" : cell(risk.recommendation())).append(" | ")
					.append(links(risk.relatedCriterionIds())).append(" | ").append(links(risk.questionIds()))
					.append(" |\n");
			}
			md.append('\n');
		}
		list("Edge cases", tests.edgeCases(),
				edgeCase -> anchor(edgeCase.id()) + "**" + cell(edgeCase.id()) + "** " + text(edgeCase.description())
						+ suffix("criteria", edgeCase.relatedCriterionIds())
						+ (edgeCase.scenarioIds().isEmpty() ? " – *no scenario*"
								: " – tested by " + links(edgeCase.scenarioIds())));
	}

	private void qualityReview() {
		var review = report.qualityReview();
		heading("quality-review", "Quality Review");
		md.append("Findings of the Quality Reviewer: an AI assessment. They never change the generated items; Java "
				+ "uses them as one input of the quality gate.\n\n");
		if (review.status() == EngineeringReport.ReviewStatus.UNAVAILABLE) {
			md.append("The quality review is unavailable: ").append(text(String.valueOf(review.unavailableReason())))
				.append(". The generated content was not reviewed.\n\n");
			review.violations().forEach(violation -> md.append("- ").append(text(violation)).append('\n'));
			if (!review.violations().isEmpty()) {
				md.append('\n');
			}
			return;
		}
		if (review.issues().isEmpty()) {
			md.append("The Quality Reviewer reported no issues.\n\n");
			return;
		}
		md.append("| ID | Severity | Kind | Dimension | Refers to | Finding | Recommended action |\n")
			.append("|---|---|---|---|---|---|---|\n");
		for (QualityIssue issue : review.issues()) {
			List<String> refs = new ArrayList<>();
			if (!issue.affectedArtifactIds().isEmpty()) {
				refs.add(links(issue.affectedArtifactIds()));
			}
			if (!issue.questionIds().isEmpty()) {
				refs.add("questions " + links(issue.questionIds()));
			}
			if (!issue.supportingSources().isEmpty()) {
				refs.add("sources " + issue.supportingSources()
					.stream()
					.map(source -> sourceLink(source.sourceId()))
					.collect(Collectors.joining(", ")));
			}
			md.append("| ").append(anchor(issue.id())).append(cell(issue.id())).append(" | ").append(issue.severity())
				.append(" | ").append(issue.kind() == QualityIssue.Kind.ARTIFACT_DEFECT ? "defect" : "business decision")
				.append(" | ").append(issue.dimension()).append(" | ").append(String.join("; ", refs)).append(" | ")
				.append(cell(issue.explanation())).append(" | ").append(cell(issue.recommendedAction())).append(" |\n");
		}
		md.append('\n');
	}

	private void reportStatus() {
		var gate = report.qualityGate();
		heading("report-status", "Report Status");
		md.append("**").append(report.status()).append("** (execution ").append(report.executionStatus())
			.append("). ").append(text(report.statusNote())).append("\n\n");
		md.append("> ").append(text(gate.note())).append("\n\n");
		md.append("### Quality gate issues\n\n");
		if (gate.issues().isEmpty()) {
			md.append("None.\n\n");
		}
		else {
			md.append("| Category | Code | Found by | Items | Issue |\n|---|---|---|---|---|\n");
			for (ValidationIssue issue : gate.issues()) {
				md.append("| ").append(issue.category()).append(" | ").append(issue.code()).append(" | ")
					.append(issue.origin() == ValidationIssue.Origin.DETERMINISTIC ? "Java" : "Quality Reviewer")
					.append(" | ").append(links(issue.artifactIds())).append(" | ").append(cell(issue.message()))
					.append(" |\n");
			}
			md.append('\n');
		}
		md.append("### Workflow\n\n| Stage | Agent | Prompt version | Duration |\n|---|---|---|---|\n");
		report.stages()
			.forEach(stage -> md.append("| ").append(stage.stage()).append(" | ").append(cell(stage.agent())).append(" | ")
				.append(cell(stage.promptVersion())).append(" | ").append(seconds(stage.durationMs())).append(" |\n"));
		md.append('\n');
	}

	// --- anchors and links ---

	/** Stable anchor of an item id: lower case, every other character than a-z and 0-9 as '-'. */
	static String anchorOf(String id) {
		return id.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "-");
	}

	private String anchor(String id) {
		return "<a id=\"" + anchorOf(id) + "\"></a>";
	}

	private String sourceAnchor(String id) {
		return "<a id=\"" + SOURCE_PREFIX + anchorOf(id) + "\"></a>";
	}

	private String link(@Nullable String id) {
		if (id == null) {
			return "–";
		}
		return anchoredItems.contains(id) ? "[" + linkText(id) + "](#" + anchorOf(id) + ")" : cell(id);
	}

	private String sourceLink(String id) {
		return anchoredSources.contains(id) ? "[" + linkText(id) + "](#" + SOURCE_PREFIX + anchorOf(id) + ")" : cell(id);
	}

	private String links(List<String> ids) {
		return ids.isEmpty() ? "–" : ids.stream().map(this::link).collect(Collectors.joining(", "));
	}

	private String evidence(List<String> factIds, List<String> sourceIds) {
		if (factIds.isEmpty() && sourceIds.isEmpty()) {
			return "–";
		}
		return Stream.concat(factIds.stream().map(this::link), sourceIds.stream().map(this::sourceLink))
			.collect(Collectors.joining(", "));
	}

	private String grounding(Grounding grounding) {
		List<String> parts = new ArrayList<>();
		parts.add(grounding.basis());
		if (!grounding.factIds().isEmpty()) {
			parts.add("facts " + links(grounding.factIds()));
		}
		if (!grounding.sources().isEmpty()) {
			parts.add("sources " + grounding.sources()
				.stream()
				.map(source -> sourceLink(source.sourceId()))
				.collect(Collectors.joining(", ")));
		}
		if (!grounding.assumptionIds().isEmpty()) {
			parts.add("assumptions " + links(grounding.assumptionIds()));
		}
		if (!grounding.questionIds().isEmpty()) {
			parts.add("open questions " + links(grounding.questionIds()));
		}
		return String.join(" · ", parts);
	}

	private String sources(List<SourceReference> sources) {
		if (sources.isEmpty()) {
			return "–";
		}
		return sources.stream()
			.map(source -> sourceLink(source.sourceId())
					+ (source.excerpt() == null ? "" : ": “" + cell(source.excerpt()) + "”"))
			.collect(Collectors.joining("<br>"));
	}

	private String sourceSuffix(List<SourceReference> sources) {
		return sources.isEmpty() ? "" : " (sources " + sources.stream()
			.map(source -> sourceLink(source.sourceId()))
			.collect(Collectors.joining(", ")) + ")";
	}

	private String suffix(String label, List<String> ids) {
		return ids.isEmpty() ? "" : " (" + label + " " + links(ids) + ")";
	}

	private String blocking(String questionId) {
		UnresolvedQuestion question = questions.get(questionId);
		if (question == null || !question.blocking()) {
			return "";
		}
		return " – **blocking**" + (question.blockedCriterionIds().isEmpty() ? ""
				: ": blocks " + links(question.blockedCriterionIds()));
	}

	// --- formatting ---

	private void heading(String anchor, String title) {
		md.append("<a id=\"").append(anchor).append("\"></a>\n\n## ").append(title).append("\n\n");
	}

	private <T> void list(String title, List<T> items, Function<T, String> line) {
		if (items.isEmpty()) {
			return;
		}
		md.append("### ").append(title).append("\n\n");
		items.forEach(item -> md.append("- ").append(line.apply(item)).append('\n'));
		md.append('\n');
	}

	private void row(String label, String value) {
		md.append("| ").append(label).append(" | ").append(value).append(" |\n");
	}

	/** "2 of 3 (66.7 %)"; "0 of 0 (n/a)" when the share is not defined. */
	static String ratio(Ratio ratio) {
		return ratio.count() + " of " + ratio.total() + " ("
				+ (ratio.percent() == null ? "n/a" : ratio.percent().toPlainString() + " %") + ")";
	}

	private static String seconds(long millis) {
		return String.format(Locale.ROOT, "%.1f s", millis / 1000.0);
	}

	/**
	 * Inline Markdown syntax: escaped brackets disable links, images and reference links (an image is
	 * {@code ![...](...)}), plus code spans, emphasis, strikethrough and table cells.
	 */
	private static final String INLINE_SYNTAX = "\\`*_[]~|";

	/** Characters that start a block (heading, list, quote, setext underline) at the start of a line. */
	private static final String BLOCK_START = "#-+>=";

	/**
	 * Escapes untrusted text (model output, sources, brief) for inline Markdown: {@code &} and
	 * {@code <} become entities (no HTML tag, autolink or entity), and the characters of every
	 * inline construct get a backslash, so text such as {@code ![x](https://...)} or
	 * {@code [click](https://...)} renders literally: no image is loaded and no link hides its target.
	 * Bare URLs are left as written: GitHub-flavoured renderers may still autolink them, showing the
	 * full address (the text is not altered to prevent that).
	 */
	private static String escapeInline(String value) {
		StringBuilder escaped = new StringBuilder(value.length() + 16);
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if (c == '&') {
				escaped.append("&amp;");
			}
			else if (c == '<') {
				escaped.append("&lt;");
			}
			else {
				if (INLINE_SYNTAX.indexOf(c) >= 0) {
					escaped.append('\\');
				}
				escaped.append(c);
			}
		}
		return escaped.toString();
	}

	/** One line of a quoted block: inline syntax escaped and no block construct at its start. */
	static String quotedLine(String line) {
		String escaped = escapeInline(line.strip());
		return !escaped.isEmpty() && BLOCK_START.indexOf(escaped.charAt(0)) >= 0 ? "\\" + escaped : escaped;
	}

	/** Inline text: one line, every inline Markdown construct and HTML escaped. */
	static String text(String value) {
		return escapeInline(value.replaceAll("\\s*\\R\\s*", " ").strip());
	}

	/** Table cell text: like {@link #text}; pipes are escaped there too. */
	static String cell(String value) {
		return text(value);
	}

	private static String linkText(String id) {
		return cell(id);
	}

}
