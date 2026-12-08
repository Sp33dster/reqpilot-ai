package com.reqpilot.reqpilot_ai.report;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.Assumption;
import com.reqpilot.reqpilot_ai.agent.BlockedCriterion;
import com.reqpilot.reqpilot_ai.agent.ClarificationQuestion;
import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.agent.EdgeCase;
import com.reqpilot.reqpilot_ai.agent.KnowledgeGap;
import com.reqpilot.reqpilot_ai.agent.TechnicalQuestion;
import com.reqpilot.reqpilot_ai.agent.TechnicalRisk;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

/**
 * The JSON report of an analysis. Sections keep confirmed source data ({@link SourceContext}),
 * AI-generated content ({@link GeneratedRequirements}, {@link TestSpecification}) and undecided
 * items ({@link OpenItems}) apart. All ids, texts and references are copied from the agent
 * outputs; {@link Coverage} and the criterion-to-scenario links are computed by Java.
 *
 * @param status always {@link ReportStatus#PRELIMINARY} until the Quality Reviewer and the
 * Quality Gate exist
 */
public record EngineeringReport(UUID analysisId, ReportStatus status, String statusNote, Instant startedAt,
		Instant finishedAt, Request request, List<Stage> stages, SourceContext sourceContext,
		GeneratedRequirements generatedRequirements, TestSpecification testSpecification, OpenItems openItems,
		Coverage coverage) {

	public static final String PRELIMINARY_NOTE = "Preliminary analysis produced by three of four agents "
			+ "(Context Discovery, Business Analyst, Technical & QA). It has not been checked by the Quality Reviewer "
			+ "or a Quality Gate and is not ready for review. Generated items are proposals, not confirmed requirements.";

	public enum ReportStatus {

		/** Three-agent result, not reviewed. {@code READY_FOR_REVIEW} follows with the Quality Gate. */
		PRELIMINARY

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

}
