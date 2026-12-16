package com.reqpilot.reqpilot_ai.evaluation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewFixtures;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.analysis.ReviewOutcome;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import com.reqpilot.reqpilot_ai.evaluation.EvaluationSummary.Verdict;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.Category;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.Expectation;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.GoldenCase;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.Request;
import com.reqpilot.reqpilot_ai.report.AnalysisFailure;
import com.reqpilot.reqpilot_ai.report.AnalysisRun;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.ReportStatus;
import com.reqpilot.reqpilot_ai.report.EngineeringReportAssembler;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EvaluationScorerTest {

	private static final List<StageExecution> STAGES = List.of(
			new StageExecution(AnalysisStage.CONTEXT_DISCOVERY, "context-discovery", "context-discovery/v2", 1_000,
					new LlmUsage(1, List.of("claude"), 900L, 100L, 1_000L)),
			new StageExecution(AnalysisStage.BUSINESS_ANALYSIS, "business-analyst", "business-analyst/v2", 2_000,
					new LlmUsage(1, List.of("claude"), 1_200L, 300L, 1_500L)));

	private static final TechnicalSpecification TECHNICAL = TechnicalQaFixtures.technicalSpecification();

	private final EngineeringReport report = new EngineeringReportAssembler().assemble(new AnalysisResult(
			UUID.randomUUID(), Instant.EPOCH, Instant.EPOCH.plusSeconds(3), STAGES, TECHNICAL,
			new ReviewOutcome.Completed(QualityReviewFixtures.review(TECHNICAL))));

	private static GoldenCase goldenCase(ExecutionStatus expected, List<ReportStatus> statuses) {
		return new GoldenCase("GC-T", "test", Category.MISSING_BUSINESS_RULES,
				new Request("ECOMMERCE", "LOYALTY", "Points."), expected,
				expected == ExecutionStatus.FAILED ? "AI_OUTPUT_REJECTED" : null, statuses, "rationale",
				List.of(new Expectation("F1", "guests", List.of("guest")), new Expectation("F2", "zero", List.of("zero"))),
				List.of(new Expectation("A1", "refunds", List.of("refund")),
						new Expectation("A2", "expiry", List.of("points expire"))),
				List.of("US-LOY-01", "US-LOY-99"),
				List.of(new Expectation("X1", "invented rule", List.of("guests cannot join"))));
	}

	private AnalysisRun completedRun(List<StageExecution> stages) {
		return new AnalysisRun(report.analysisId(), "ECOMMERCE", "LOYALTY", "Points.", ExecutionStatus.COMPLETED,
				report.status(), List.of("claude"), List.of(), stages, null, Instant.EPOCH, Instant.EPOCH,
				Instant.EPOCH.plusSeconds(3), 3_000L);
	}

	@Test
	void scoresACompletedReportWithKeywordProxiesAndCitedSources() {
		CaseScore score = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of(report.status())),
				completedRun(STAGES), report);

		assertThat(score.outcomeAsExpected()).isTrue();
		assertThat(score.detectedAmbiguities()).containsExactly("A1");
		assertThat(score.missedAmbiguities()).containsExactly("A2");
		assertThat(score.foundFacts()).containsExactly("F1");
		assertThat(score.missingFacts()).containsExactly("F2");
		assertThat(score.citedRequiredSources()).containsExactly("US-LOY-01");
		assertThat(score.missingRequiredSources()).containsExactly("US-LOY-99");
		// the forbidden keyword occurs in a confirmed fact: counted as unsupported
		assertThat(score.unsupportedConfirmedClaims()).anySatisfy(claim -> assertThat(claim).startsWith("X1 "));
		assertThat(score.structurallyValid()).isTrue();
		assertThat(score.receivedAgentOutputs()).isEqualTo(2);
		assertThat(score.validAgentOutputs()).isEqualTo(2);
		assertThat(score.testableCriteria()).isEqualTo(report.traceability().metrics().testableCoverage().total());
		assertThat(score.confirmedFactsWithSources()).isEqualTo(score.confirmedFacts());
		assertThat(score.totalTokens()).isEqualTo(2_500L);
		assertThat(score.durationMs()).isEqualTo(3_000L);
	}

	@Test
	void reportsAnUnexpectedStatusAsNotAsExpected() {
		ReportStatus other = report.status() == ReportStatus.READY_FOR_REVIEW ? ReportStatus.REVISION_REQUIRED
				: ReportStatus.READY_FOR_REVIEW;

		assertThat(EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of(other)), completedRun(STAGES),
				report).outcomeAsExpected()).isFalse();
	}

	@Test
	void neverInventsTokenCountsWhenAStageDidNotReportThem() {
		List<StageExecution> stages = List.of(STAGES.get(0), new StageExecution(AnalysisStage.BUSINESS_ANALYSIS,
				"business-analyst", "business-analyst/v2", 2_000, new LlmUsage(1, List.of("claude"), null, null, null)));

		CaseScore score = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(stages),
				report);

		assertThat(score.totalTokens()).isNull();
		assertThat(score.promptTokens()).isNull();
		assertThat(score.chatCalls()).isEqualTo(2);
	}

	@Test
	void countsARejectedOutputAsAnInvalidFirstPassOutput() {
		var failure = new AnalysisFailure(AnalysisStage.BUSINESS_ANALYSIS, AnalysisFailure.Type.AI_OUTPUT_REJECTED,
				"The output of business-analyst failed validation.", List.of("userStories is missing"));
		var run = new AnalysisRun(UUID.randomUUID(), "ECOMMERCE", "LOYALTY", "Points.", ExecutionStatus.FAILED, null,
				List.of(), List.of(), List.of(STAGES.get(0)), failure, Instant.EPOCH, Instant.EPOCH, Instant.EPOCH, 10L);

		CaseScore score = EvaluationScorer.score(goldenCase(ExecutionStatus.FAILED, List.of()), run, null);

		assertThat(score.outcomeAsExpected()).isTrue();
		assertThat(score.receivedAgentOutputs()).isEqualTo(2);
		assertThat(score.validAgentOutputs()).isEqualTo(1);
		assertThat(score.structurallyValid()).isNull();
		// the rejected stage's call is not stored: tokens unknown, not the sum of the stored stage
		assertThat(score.totalTokens()).isNull();
		assertThat(score.missedAmbiguities()).containsExactly("A1", "A2");
		assertThat(score.missingRequiredSources()).containsExactly("US-LOY-01", "US-LOY-99");
	}

	@Test
	void countsEveryUnsupportedClaimOnceAndKeepsPromptVersions() {
		CaseScore score = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(STAGES),
				report);

		// the fixture's facts all cite confirmed sources: only the forbidden keyword group counts
		assertThat(score.unsupportedConfirmedClaims()).containsExactly("X1 " + factId());
		assertThat(score.stages()).extracting(CaseScore.StageLatency::promptVersion)
			.containsExactly("context-discovery/v2", "business-analyst/v2");
		assertThat(score.evaluationError()).isNull();
		assertThat(score.withEvaluationError("java.lang.IllegalStateException")).satisfies(errored -> {
			assertThat(errored.outcomeAsExpected()).isFalse();
			assertThat(errored.evaluationError()).isEqualTo("java.lang.IllegalStateException");
		});
	}

	@Test
	void countsGateFindingsOnlyForFactsAndBusinessRequirementsAndOncePerArtifact() {
		String criterion = report.generatedRequirements().acceptanceCriteria().getFirst().id();
		List<ValidationIssue> issues = List.of(
				new ValidationIssue(ValidationIssue.Code.GROUNDED_WITHOUT_EVIDENCE, ValidationIssue.Origin.DETERMINISTIC,
						List.of(criterion), "m"),
				new ValidationIssue(ValidationIssue.Code.UNSUPPORTED_CONFIRMED_FACT, ValidationIssue.Origin.DETERMINISTIC,
						List.of(factId()), "m"),
				new ValidationIssue(ValidationIssue.Code.UNSUPPORTED_CONFIRMED_FACT, ValidationIssue.Origin.DETERMINISTIC,
						List.of(factId()), "m"));
		EngineeringReport flagged = withGateIssues(issues);
		GoldenCase noForbiddenClaims = goldenCase(ExecutionStatus.COMPLETED, List.of());
		noForbiddenClaims = new GoldenCase(noForbiddenClaims.id(), noForbiddenClaims.title(), noForbiddenClaims.category(),
				noForbiddenClaims.request(), noForbiddenClaims.expectedExecution(), null, List.of(), "rationale",
				List.of(), List.of(), List.of(), List.of());

		assertThat(EvaluationScorer.score(noForbiddenClaims, completedRun(STAGES), flagged).unsupportedConfirmedClaims())
			.containsExactly("UNSUPPORTED_CONFIRMED_FACT " + factId());
		// the forbidden keyword already counts this fact: the gate finding on it is not counted again
		assertThat(EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(STAGES), flagged)
			.unsupportedConfirmedClaims()).containsExactly("X1 " + factId());
	}

	@Test
	void treatsTokensAsUnknownWhenTheReviewWasUnavailable() {
		EngineeringReport withoutReview = new EngineeringReportAssembler().assemble(new AnalysisResult(UUID.randomUUID(),
				Instant.EPOCH, Instant.EPOCH.plusSeconds(3), STAGES, TECHNICAL,
				new ReviewOutcome.Unavailable("quality review output rejected", List.of("issues[0].kind is missing"))));

		CaseScore score = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(STAGES),
				withoutReview);

		assertThat(score.chatCalls()).isEqualTo(2);
		assertThat(score.totalTokens()).isNull();
		assertThat(EvaluationSummary.of("claude", List.of(score)).totalTokens()).isNull();
	}

	@Test
	void knowsThatARunStoppedBeforeTheFirstCallUsedNoTokens() {
		var failure = new AnalysisFailure(AnalysisStage.CONTEXT_DISCOVERY, AnalysisFailure.Type.PROJECT_NOT_FOUND,
				"Project or feature area not found.", List.of());
		var run = new AnalysisRun(UUID.randomUUID(), "MARKETPLACE", "SELLERS", "Points.", ExecutionStatus.FAILED, null,
				List.of(), List.of(), List.of(), failure, Instant.EPOCH, Instant.EPOCH, Instant.EPOCH, 5L);
		CaseScore notFound = EvaluationScorer.score(goldenCase(ExecutionStatus.FAILED, List.of()), run, null);
		CaseScore completed = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(STAGES),
				report);

		assertThat(notFound.totalTokens()).isZero();
		assertThat(EvaluationSummary.of("claude", List.of(completed, notFound)).totalTokens()).isEqualTo(2_500L);
	}

	@Test
	void countsReportsRejectedByStructuralValidationAgainstStructuralValidity() {
		CaseScore completed = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(STAGES),
				report);
		var failure = new AnalysisFailure(null, AnalysisFailure.Type.REPORT_VALIDATION_FAILED,
				"The assembled report is structurally invalid.", List.of("id AC-001 is used by 2 items"));
		var rejectedRun = new AnalysisRun(UUID.randomUUID(), "ECOMMERCE", "LOYALTY", "Points.", ExecutionStatus.FAILED,
				null, List.of(), List.of(), STAGES, failure, Instant.EPOCH, Instant.EPOCH, Instant.EPOCH, 10L);
		CaseScore rejected = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), rejectedRun, null);

		EvaluationSummary summary = EvaluationSummary.of("claude", List.of(completed, rejected));

		assertThat(rejected.structurallyValid()).isFalse();
		assertThat(summary.structuralValidity().count()).isEqualTo(1);
		assertThat(summary.structuralValidity().total()).isEqualTo(2);
		assertThat(summary.targets().get(1).verdict()).isEqualTo(Verdict.NOT_MET);
	}

	@Test
	void reportsNoTokenTotalWhenAnyRunDidNotReportTokens() {
		CaseScore reported = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(STAGES),
				report);
		CaseScore unreported = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()),
				completedRun(List.of(new StageExecution(AnalysisStage.CONTEXT_DISCOVERY, "context-discovery",
						"context-discovery/v2", 1_000, new LlmUsage(1, List.of("claude"), null, null, null)))),
				report);

		EvaluationSummary partial = EvaluationSummary.of("claude", List.of(reported, unreported));
		EvaluationSummary none = EvaluationSummary.of("claude", List.of(unreported));

		assertThat(partial.totalTokens()).isNull();
		assertThat(partial.runsWithUnknownTokens()).isEqualTo(1);
		assertThat(none.totalTokens()).isNull();
		assertThat(EvaluationResultWriter.markdown("run-1", none, List.of(unreported)))
			.contains("| Tokens reported by the provider (sum) | not reported (1 runs with unknown usage");
	}

	@Test
	void matchesSourcesByIdChildIdOrDocumentPrefix() {
		assertThat(EvaluationScorer.matchesSource("US-PAY-04", "US-PAY-04")).isTrue();
		assertThat(EvaluationScorer.matchesSource("US-PAY-04-AC1", "US-PAY-04")).isTrue();
		assertThat(EvaluationScorer.matchesSource("US-PAY-041", "US-PAY-04")).isFalse();
		assertThat(EvaluationScorer.matchesSource("business-rules#7", "business-rules#")).isTrue();
		assertThat(EvaluationScorer.matchesSource("qa-standards#1", "business-rules#")).isFalse();
	}

	@Test
	void comparesTargetsExactlyAndNeverReportsUnmeasuredTargetsAsMet() {
		CaseScore completed = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(STAGES),
				report);

		EvaluationSummary summary = EvaluationSummary.of("claude", List.of(completed));
		EvaluationSummary empty = EvaluationSummary.of("claude", List.of());

		assertThat(summary.ambiguityDetection().count()).isEqualTo(1);
		assertThat(summary.ambiguityDetection().total()).isEqualTo(2);
		assertThat(summary.targets()).first().satisfies(target -> assertThat(target.verdict()).isEqualTo(Verdict.NOT_MET));
		assertThat(summary.targets()).last().satisfies(target -> assertThat(target.verdict()).isEqualTo(Verdict.NOT_MET));
		assertThat(summary.totalTokens()).isEqualTo(2_500L);
		assertThat(empty.targets()).allSatisfy(target -> assertThat(target.verdict()).isEqualTo(Verdict.NOT_MEASURED));
		assertThat(empty.totalTokens()).isNull();
	}

	@Test
	void writesJsonAndMarkdownFiles(@TempDir Path directory) throws Exception {
		CaseScore completed = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(STAGES),
				report);

		EvaluationResultWriter.write(directory, "run-1", EvaluationSummary.of("claude", List.of(completed)),
				List.of(completed));

		assertThat(Files.readString(directory.resolve("run-1.json"))).contains("\"caseId\"", "\"targets\"");
		assertThat(directory.resolve("run-1.md")).exists();
	}

	@Test
	void writesMeasurementsAndAnEmptyHumanAssessment() {
		CaseScore completed = EvaluationScorer.score(goldenCase(ExecutionStatus.COMPLETED, List.of()), completedRun(STAGES),
				report);

		String markdown = EvaluationResultWriter.markdown("run-1", EvaluationSummary.of("claude", List.of(completed)),
				List.of(completed));

		assertThat(markdown).contains("## Targets (measured in this run)", "| Detection of predefined ambiguities",
				"50 % (1 of 2)", "## Human assessment (to fill in)", "| GC-T | | | | | |");
	}

	/** Id of the fixture fact "Guests cannot join the loyalty programme." */
	private String factId() {
		return report.sourceContext()
			.confirmedFacts()
			.stream()
			.filter(fact -> fact.statement().startsWith("Guests cannot join"))
			.findFirst()
			.orElseThrow()
			.id();
	}

	private EngineeringReport withGateIssues(List<ValidationIssue> issues) {
		EngineeringReport r = report;
		return new EngineeringReport(r.analysisId(), r.executionStatus(), r.status(), r.statusNote(), r.startedAt(),
				r.finishedAt(), r.request(), r.stages(), r.sourceContext(), r.generatedRequirements(),
				r.testSpecification(), r.openItems(), r.coverage(), r.qualityReview(),
				new EngineeringReport.QualityGate(issues, r.qualityGate().unresolvedQuestions(), r.qualityGate().note()),
				r.traceability());
	}

}
