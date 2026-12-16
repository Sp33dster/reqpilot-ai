package com.reqpilot.reqpilot_ai.evaluation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Stream;

import com.reqpilot.reqpilot_ai.agent.ConfirmedFact;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import com.reqpilot.reqpilot_ai.evaluation.CaseScore.StageLatency;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.Expectation;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.GoldenCase;
import com.reqpilot.reqpilot_ai.report.AnalysisFailure;
import com.reqpilot.reqpilot_ai.report.AnalysisRun;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.Grounding;
import com.reqpilot.reqpilot_ai.report.quality.Ratio;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsage;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;
import org.jspecify.annotations.Nullable;

/**
 * Scores one analysis against its golden case, deterministically: no LLM, no semantic judgement.
 *
 * <ul>
 * <li>Ambiguities: searched in clarification questions, technical questions, knowledge gaps,
 * assumptions, blocked-criterion reasons and the Quality Reviewer's questions and issues.</li>
 * <li>Expected facts and forbidden claims: searched in confirmed facts (and, for forbidden claims,
 * in source-grounded business requirements).</li>
 * <li>Required sources: every source id cited anywhere in the report, by id or id prefix.</li>
 * </ul>
 * Keyword matches are proxies: they can miss a correct paraphrase or accept an unrelated mention.
 * They are reported for human assessment, not as proof of semantic correctness.
 */
final class EvaluationScorer {

	private EvaluationScorer() {
	}

	static CaseScore score(GoldenCase goldenCase, AnalysisRun run, @Nullable EngineeringReport report) {
		@Nullable AnalysisFailure failure = run.failure();
		String failureType = failure == null ? null : failure.type().name();

		List<String> detected = new ArrayList<>();
		List<String> missed = new ArrayList<>();
		List<String> found = new ArrayList<>();
		List<String> missing = new ArrayList<>();
		List<String> cited = new ArrayList<>();
		List<String> uncited = new ArrayList<>();
		List<String> unsupported = new ArrayList<>();
		if (report != null) {
			String openItems = openItemsText(report);
			split(goldenCase.knownAmbiguities(), openItems, detected, missed);
			String facts = String.join("\n", report.sourceContext().confirmedFacts().stream().map(ConfirmedFact::statement).toList());
			split(goldenCase.expectedFacts(), facts, found, missing);
			List<String> citedIds = citedSourceIds(report);
			for (String required : goldenCase.requiredSources()) {
				(citedIds.stream().anyMatch(id -> matchesSource(id, required)) ? cited : uncited).add(required);
			}
			unsupported.addAll(unsupportedConfirmedClaims(goldenCase, report));
		}
		else {
			goldenCase.knownAmbiguities().forEach(item -> missed.add(item.id()));
			goldenCase.expectedFacts().forEach(item -> missing.add(item.id()));
			uncited.addAll(goldenCase.requiredSources());
		}

		int received = run.stages().size();
		int valid = run.stages().size();
		if (failure != null && (failure.type() == AnalysisFailure.Type.AI_OUTPUT_REJECTED
				|| failure.type() == AnalysisFailure.Type.AI_OUTPUT_UNREADABLE)) {
			received++;
		}
		if (report != null && reviewOutputRejected(report.qualityReview())) {
			received++;
		}

		@Nullable Boolean structurallyValid = null;
		if (report != null) {
			structurallyValid = report.qualityGate()
				.issues()
				.stream()
				.noneMatch(issue -> issue.category() == ValidationIssue.Category.STRUCTURE);
		}
		else if (failure != null && failure.type() == AnalysisFailure.Type.REPORT_VALIDATION_FAILED) {
			structurallyValid = Boolean.FALSE;
		}

		Ratio testable = report == null ? Ratio.of(0, 0) : report.traceability().metrics().testableCoverage();
		Ratio factsWithSources = report == null ? Ratio.of(0, 0)
				: report.traceability().metrics().confirmedFactsWithSourceReferences();
		int confirmedFacts = report == null ? 0 : report.sourceContext().confirmedFacts().size();
		boolean usageComplete = usageComplete(run, report);

		return new CaseScore(goldenCase.id(), goldenCase.category(), run.executionStatus(), run.reportStatus(),
				failureType, outcomeAsExpected(goldenCase, run, failureType), detected, missed, found, missing, cited,
				uncited, received, valid, structurallyValid,
				report == null ? 0 : report.traceability().metrics().acceptanceCriteria(), testable.total(),
				testable.count(), confirmedFacts, factsWithSources.count(), unsupported, run.durationMs(),
				run.stages()
					.stream()
					.map(stage -> new StageLatency(stage.stage().name(), stage.agent(), stage.promptVersion(),
							stage.durationMs(), stage.usage().totalTokens()))
					.toList(),
				run.stages().stream().mapToInt(stage -> stage.usage().chatCalls()).sum(),
				usageComplete ? sumTokens(run.stages(), LlmUsage::promptTokens) : null,
				usageComplete ? sumTokens(run.stages(), LlmUsage::completionTokens) : null,
				usageComplete ? sumTokens(run.stages(), LlmUsage::totalTokens) : null, run.modelIds(),
				run.promptVersions(), null);
	}

	/**
	 * Unsupported claims presented as confirmed business rules, at most one entry per artifact: a
	 * confirmed fact or a source-grounded business requirement that matches a forbidden-claim keyword
	 * group ({@code <claim id> <artifact id>}), or that the quality gate flags as unsupported
	 * ({@code <issue code> <artifact id>}). Findings on stories, criteria or scope boundaries are not
	 * business rules and are not counted here.
	 */
	private static List<String> unsupportedConfirmedClaims(GoldenCase goldenCase, EngineeringReport report) {
		Map<String, String> statements = new LinkedHashMap<>();
		report.sourceContext().confirmedFacts().forEach(fact -> statements.put(fact.id(), fact.statement()));
		report.generatedRequirements()
			.businessRequirements()
			.stream()
			.filter(requirement -> "SOURCE_GROUNDED".equals(requirement.grounding().basis()))
			.forEach(requirement -> statements.put(requirement.id(), requirement.statement()));

		Map<String, String> unsupported = new LinkedHashMap<>();
		statements.forEach((artifactId, statement) -> goldenCase.forbiddenConfirmedClaims()
			.stream()
			.filter(claim -> claim.foundIn(statement))
			.findFirst()
			.ifPresent(claim -> unsupported.put(artifactId, claim.id() + " " + artifactId)));
		report.qualityGate()
			.issues()
			.stream()
			.filter(issue -> issue.code() == ValidationIssue.Code.UNSUPPORTED_CONFIRMED_FACT
					|| issue.code() == ValidationIssue.Code.GROUNDED_WITHOUT_EVIDENCE)
			.forEach(issue -> issue.artifactIds()
				.stream()
				.filter(statements::containsKey)
				.forEach(artifactId -> unsupported.putIfAbsent(artifactId, issue.code() + " " + artifactId)));
		return List.copyOf(unsupported.values());
	}

	/**
	 * Whether the stored stages hold every chat call of the run. A stage that failed (rejected or
	 * unreadable output, failed call) and an unavailable Quality Reviewer are not stored as stages, so
	 * their calls and tokens are unknown. A run stopped before the first LLM call
	 * ({@code PROJECT_NOT_FOUND}) made no call.
	 */
	private static boolean usageComplete(AnalysisRun run, @Nullable EngineeringReport report) {
		@Nullable AnalysisFailure failure = run.failure();
		if (failure != null) {
			return failure.type() == AnalysisFailure.Type.PROJECT_NOT_FOUND;
		}
		return report == null || report.qualityReview().status() != EngineeringReport.ReviewStatus.UNAVAILABLE;
	}

	static boolean outcomeAsExpected(GoldenCase goldenCase, AnalysisRun run, @Nullable String failureType) {
		if (run.executionStatus() != goldenCase.expectedExecution()) {
			return false;
		}
		if (goldenCase.expectedExecution() == ExecutionStatus.FAILED) {
			return goldenCase.expectedFailureType() == null
					|| goldenCase.expectedFailureType().equals(failureType);
		}
		return goldenCase.acceptableReportStatuses().isEmpty()
				|| goldenCase.acceptableReportStatuses().contains(run.reportStatus());
	}

	/** {@code US-PAY-04} matches {@code US-PAY-04} and {@code US-PAY-04-AC1}; {@code business-rules#} any chunk. */
	static boolean matchesSource(String citedId, String required) {
		return citedId.equals(required) || required.endsWith("#") && citedId.startsWith(required)
				|| citedId.startsWith(required + "-");
	}

	/** The reviewer answered, but its output was rejected or unreadable (not a failed call). */
	private static boolean reviewOutputRejected(EngineeringReport.Review review) {
		if (review.status() != EngineeringReport.ReviewStatus.UNAVAILABLE) {
			return false;
		}
		String reason = Objects.requireNonNullElse(review.unavailableReason(), "");
		return !review.violations().isEmpty() || reason.contains("output rejected")
				|| reason.contains("LlmResponseFormatException");
	}

	private static void split(List<Expectation> expectations, String text, List<String> found, List<String> missed) {
		for (Expectation expectation : expectations) {
			(expectation.foundIn(text) ? found : missed).add(expectation.id());
		}
	}

	private static String openItemsText(EngineeringReport report) {
		var open = report.openItems();
		var review = report.qualityReview();
		return Stream.of(open.clarificationQuestions().stream().map(q -> q.question() + " " + q.rationale()),
				open.technicalQuestions().stream().map(q -> q.question() + " " + q.rationale()),
				open.knowledgeGaps().stream().map(gap -> gap.description()),
				open.assumptions().stream().map(assumption -> assumption.statement() + " " + assumption.rationale()),
				open.blockedCriteria().stream().map(blocked -> blocked.reason()),
				review.unresolvedQuestions().stream().map(q -> q.question() + " " + q.rationale()),
				review.issues().stream().map(issue -> issue.explanation()))
			.flatMap(Function.identity())
			.reduce("", (all, item) -> all + "\n" + item);
	}

	private static List<String> citedSourceIds(EngineeringReport report) {
		var generated = report.generatedRequirements();
		Stream<Grounding> groundings = Stream.of(
				generated.businessRequirements().stream().map(EngineeringReport.BusinessRequirement::grounding),
				generated.userStories().stream().map(EngineeringReport.UserStory::grounding),
				generated.acceptanceCriteria().stream().map(EngineeringReport.AcceptanceCriterion::grounding),
				generated.scopeBoundaries().stream().map(EngineeringReport.ScopeBoundary::grounding))
			.flatMap(Function.identity());
		var open = report.openItems();
		return Stream.of(report.sourceContext().confirmedFacts().stream().flatMap(fact -> fact.sources().stream()),
				open.knowledgeGaps().stream().flatMap(gap -> gap.relatedSources().stream()),
				open.assumptions().stream().flatMap(assumption -> assumption.basedOn().stream()),
				open.clarificationQuestions().stream().flatMap(question -> question.relatedSources().stream()),
				groundings.flatMap(grounding -> grounding.sources().stream()),
				report.qualityReview().issues().stream().flatMap(issue -> issue.supportingSources().stream()))
			.flatMap(Function.identity())
			.map(SourceReference::sourceId)
			.distinct()
			.toList();
	}

	/** Sum of a token count over the stages with chat calls (0 without calls); {@code null} if any of them lacks it. */
	private static @Nullable Long sumTokens(List<StageExecution> stages, Function<LlmUsage, @Nullable Long> count) {
		List<LlmUsage> withCalls = stages.stream().map(StageExecution::usage).filter(usage -> usage.chatCalls() > 0).toList();
		if (withCalls.stream().anyMatch(usage -> count.apply(usage) == null)) {
			return null;
		}
		return withCalls.stream().mapToLong(usage -> Objects.requireNonNull(count.apply(usage))).sum();
	}

}
