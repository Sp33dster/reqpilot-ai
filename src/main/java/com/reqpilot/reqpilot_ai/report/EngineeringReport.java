package com.reqpilot.reqpilot_ai.report;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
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
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.report.quality.ReportStatusResolver;
import com.reqpilot.reqpilot_ai.report.quality.RequirementsTraceabilityMatrix;
import com.reqpilot.reqpilot_ai.report.quality.UnresolvedQuestion;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

/**
 * The JSON report of an analysis. Sections keep confirmed source data ({@link SourceContext}),
 * AI-generated content ({@link GeneratedRequirements}, {@link TestSpecification}) and undecided
 * items ({@link OpenItems}) apart. All ids, texts and references are copied from the agent
 * outputs; {@link Coverage} and the criterion-to-scenario links are computed by Java.
 *
 * <p>{@link Review} holds the findings of the Quality Reviewer, an AI assessment. {@link QualityGate}
 * holds the deterministic checks combined with the review findings and every open question;
 * {@link RequirementsTraceabilityMatrix} traces criteria to requirements, scenarios and evidence.
 * Both are computed by Java, and Java decides the status from them ({@link ReportStatusResolver}).
 *
 * @param executionStatus always {@code COMPLETED}: a failed execution produces no report
 * @param status decided by the quality gate; every status still requires human review and approval
 */
public record EngineeringReport(UUID analysisId, ExecutionStatus executionStatus, ReportStatus status,
		String statusNote, Instant startedAt, Instant finishedAt, Request request, List<Stage> stages,
		SourceContext sourceContext, GeneratedRequirements generatedRequirements, TestSpecification testSpecification,
		OpenItems openItems, Coverage coverage, Review qualityReview, QualityGate qualityGate,
		RequirementsTraceabilityMatrix traceability) {

	/** Version of this JSON structure, stored with every persisted report. */
	public static final int SCHEMA_VERSION = 1;

	/**
	 * This report with the requested source context: {@link ReportDetail#FULL} unchanged,
	 * {@link ReportDetail#SUMMARY} with only the existing requirements and other sources that the
	 * report cites (facts, gaps, assumptions, questions, grounding, quality issues), so every id
	 * still resolves. Generated content is never filtered. Computed from the report alone, so a
	 * stored report can be served at either detail.
	 */
	public EngineeringReport withDetail(ReportDetail detail) {
		if (detail == ReportDetail.FULL) {
			return this;
		}
		Set<String> cited = citedSourceIds();
		var sources = new SourceContext(sourceContext.project(), sourceContext.sourcesGivenToAgents(),
				sourceContext.existingRequirements().stream().filter(source -> cited.contains(source.id())).toList(),
				sourceContext.additionalSources().stream().filter(source -> cited.contains(source.id())).toList(),
				sourceContext.confirmedFacts());
		return new EngineeringReport(analysisId, executionStatus, status, statusNote, startedAt, finishedAt, request,
				stages, sources, generatedRequirements, testSpecification, openItems, coverage, qualityReview,
				qualityGate, traceability);
	}

	private Set<String> citedSourceIds() {
		Stream<Grounding> groundings = Stream.of(generatedRequirements.businessRequirements().stream().map(BusinessRequirement::grounding),
				generatedRequirements.userStories().stream().map(UserStory::grounding),
				generatedRequirements.acceptanceCriteria().stream().map(AcceptanceCriterion::grounding),
				generatedRequirements.scopeBoundaries().stream().map(ScopeBoundary::grounding))
			.flatMap(Function.identity());
		return Stream.of(sourceContext.confirmedFacts().stream().flatMap(fact -> fact.sources().stream()),
				openItems.knowledgeGaps().stream().flatMap(gap -> gap.relatedSources().stream()),
				openItems.assumptions().stream().flatMap(assumption -> assumption.basedOn().stream()),
				openItems.clarificationQuestions().stream().flatMap(question -> question.relatedSources().stream()),
				groundings.flatMap(grounding -> grounding.sources().stream()),
				qualityReview.issues().stream().flatMap(issue -> issue.supportingSources().stream()))
			.flatMap(Function.identity())
			.map(SourceReference::sourceId)
			.collect(Collectors.toSet());
	}

	/**
	 * Quality of a completed report. {@code FAILED} is not a report status: it is an
	 * {@link ExecutionStatus}.
	 */
	public enum ReportStatus {

		/**
		 * Passed the deterministic checks, no blocking review finding and no unresolved blocking
		 * business decision. Human review and approval are still required.
		 */
		READY_FOR_REVIEW("Passed the quality gate: no correctable defect and no blocking business decision was found. "
				+ "This is not an approval: human review and approval are required."),

		/** The analysis completed, but a business decision or missing requirement must be clarified. */
		NEEDS_CLARIFICATION("Business decisions are open (see qualityGate.unresolvedQuestions) or the quality review "
				+ "is missing (see qualityGate.issues; run the analysis again): blocked acceptance criteria stay "
				+ "undecided until the business answers. Human review is required."),

		/** Correctable artifact-quality problems: relationships, coverage, unsupported facts, review defects. */
		REVISION_REQUIRED("The report has correctable quality problems (see qualityGate.issues); open business "
				+ "decisions are listed as well. Human review is required.");

		private final String note;

		ReportStatus(String note) {
			this.note = note;
		}

		public String note() {
			return note;
		}

	}

	/**
	 * Result of the quality gate.
	 *
	 * @param issues every finding, deterministic and semantic, also those of lower precedence than
	 * the one deciding the status
	 * @param unresolvedQuestions every open business, technical and review question; blocking or not
	 * @param note what the checks prove and what they do not
	 */
	public record QualityGate(List<ValidationIssue> issues, List<UnresolvedQuestion> unresolvedQuestions,
			String note) {
	}

	public record Request(String projectId, String featureArea, String featureBrief) {
	}

	public record Stage(AnalysisStage stage, String agent, String promptVersion, long durationMs) {
	}

	/**
	 * Data read from PostgreSQL and other context sources, and facts verified against them; not
	 * generated.
	 *
	 * @param sourcesGivenToAgents number of all sources the agents received
	 * @param existingRequirements user stories and acceptance criteria of the project; with
	 * {@link ReportDetail#SUMMARY} only those cited by the analysis
	 * @param additionalSources other sources given to the agents (e.g. document chunks); empty
	 * until the knowledge module provides them; filtered like {@code existingRequirements}
	 */
	public record SourceContext(Project project, int sourcesGivenToAgents, List<ExistingRequirement> existingRequirements,
			List<AdditionalSource> additionalSources, List<ConfirmedFact> confirmedFacts) {
	}

	public record Project(String projectKey, String projectName, String featureAreaCode, String featureAreaName) {
	}

	/**
	 * @param status {@code CONFIRMED} or {@code DRAFT}
	 * @param partOf the user story an acceptance criterion belongs to
	 */
	public record ExistingRequirement(String id, SourceReference.SourceType type, String status,
			@Nullable String partOf, @Nullable String featureArea, @Nullable String title, String text) {
	}

	/** @param confirmed whether the source is confirmed content (only confirmed sources ground facts) */
	public record AdditionalSource(String id, SourceReference.SourceType type, boolean confirmed,
			@Nullable String title, String text) {
	}

	/** AI-generated; every item states how it is grounded. */
	public record GeneratedRequirements(List<BusinessRequirement> businessRequirements, List<UserStory> userStories,
			List<AcceptanceCriterion> acceptanceCriteria, List<ScopeBoundary> scopeBoundaries) {
	}

	/**
	 * @param basis {@code SOURCE_GROUNDED} (confirmed facts or sources only) or {@code PROPOSED}
	 */
	public record Grounding(String basis, List<String> factIds, List<SourceReference> sources,
			List<String> assumptionIds, List<String> questionIds) {
	}

	public record BusinessRequirement(String id, String statement, Grounding grounding) {
	}

	public record UserStory(String id, String businessRequirementId, String text, String role, String capability,
			String benefit, Grounding grounding) {
	}

	/**
	 * @param testScenarioIds scenarios verifying the criterion
	 * @param blockingQuestionIds open questions blocking it; empty if it is testable
	 */
	public record AcceptanceCriterion(String id, String userStoryId, String text, String given, String when,
			String then, Grounding grounding, List<String> testScenarioIds, List<String> blockingQuestionIds) {
	}

	/** @param kind {@code IN_SCOPE} or {@code OUT_OF_SCOPE} */
	public record ScopeBoundary(String kind, String description, Grounding grounding) {
	}

	/** AI-generated test specifications (not executed) and technical assessments. */
	public record TestSpecification(List<TestScenario> testScenarios, List<EdgeCase> edgeCases,
			List<TechnicalRisk> technicalRisks) {
	}

	/**
	 * @param pending true if the expected result depends on the open questions in
	 * {@code pendingQuestionIds}
	 */
	public record TestScenario(String id, String acceptanceCriterionId, String type, String title, String given,
			String when, String then, boolean pending, List<String> pendingQuestionIds) {
	}

	/** Everything still to be decided or confirmed by people. */
	public record OpenItems(List<ClarificationQuestion> clarificationQuestions,
			List<TechnicalQuestion> technicalQuestions, List<BlockedCriterion> blockedCriteria,
			List<Assumption> assumptions, List<KnowledgeGap> knowledgeGaps, List<String> unaddressedFactIds) {
	}

	/**
	 * Computed by Java from the specification. The three groups are disjoint:
	 * {@code coveredByScenarios + blocked + uncoveredCriterionIds.size() == acceptanceCriteria}.
	 *
	 * @param coveredByScenarios testable (not blocked) criteria with at least one scenario
	 * @param blocked criteria blocked by open questions; their scenarios, if any, are pending
	 * @param uncoveredCriterionIds testable criteria without a scenario (empty for a valid analysis;
	 * kept visible on purpose)
	 */
	public record Coverage(int acceptanceCriteria, int coveredByScenarios, int blocked,
			List<String> uncoveredCriterionIds) {
	}

	/**
	 * Findings of the Quality Reviewer (agent 4), copied unchanged, with a summary computed by Java.
	 * An assessment for the people reviewing the report: it never changes the generated items. The
	 * review is advisory: if it failed, the report is complete without it.
	 *
	 * @param status {@code COMPLETED}, or {@code UNAVAILABLE} if the reviewer's output was rejected or
	 * its call failed (no findings then)
	 * @param unavailableReason why the review is missing; {@code null} if completed
	 * @param violations contract violations of a rejected review (fields and ids only)
	 * @param issues quality issues referring to generated items by their ids
	 * @param unresolvedQuestions business questions raised by the reviewer ({@code RQ-nnn})
	 */
	public record Review(ReviewStatus status, @Nullable String unavailableReason, List<String> violations,
			List<QualityIssue> issues, List<ReviewQuestion> unresolvedQuestions, ReviewSummary summary) {
	}

	public enum ReviewStatus {

		COMPLETED, UNAVAILABLE

	}

	/**
	 * Computed by Java from the issues.
	 *
	 * @param artifactDefects issues the analysts have to correct
	 * @param businessClarifications issues waiting for a business decision
	 * @param affectedArtifactIds every generated item named by an issue, in report order
	 */
	public record ReviewSummary(int issues, int critical, int major, int minor, int artifactDefects,
			int businessClarifications, List<String> affectedArtifactIds) {
	}

}
