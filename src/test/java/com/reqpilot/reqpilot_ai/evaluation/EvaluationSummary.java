package com.reqpilot.reqpilot_ai.evaluation;

import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.report.quality.Ratio;
import org.jspecify.annotations.Nullable;

/**
 * Aggregated measurements of one evaluation run and their comparison with the initial targets.
 * A target without measurements (zero denominator) is {@code NOT_MEASURED}, never met.
 */
record EvaluationSummary(String model, int cases, Ratio outcomesAsExpected, Ratio ambiguityDetection,
		Ratio expectedFactsFound, Ratio requiredSourcesCited, Ratio firstPassOutputValidity,
		Ratio structuralValidity, Ratio testableCriteriaLinkedToScenarios,
		Ratio confirmedFactsWithSources, int unsupportedConfirmedClaims, @Nullable Long medianDurationMs,
		@Nullable Long maxDurationMs, @Nullable Long totalTokens, int runsWithUnknownTokens, List<TargetResult> targets) {

	enum Verdict {

		MET, NOT_MET, NOT_MEASURED

	}

	record TargetResult(String target, String threshold, String measured, Verdict verdict) {
	}

	static EvaluationSummary of(String model, List<CaseScore> scores) {
		Ratio ambiguities = sum(scores, s -> s.detectedAmbiguities().size(),
				s -> s.detectedAmbiguities().size() + s.missedAmbiguities().size());
		List<CaseScore> completed = scores.stream().filter(s -> s.executionStatus() == ExecutionStatus.COMPLETED).toList();
		// completed reports and reports rejected by structural validation (REPORT_VALIDATION_FAILED)
		List<CaseScore> structurallyChecked = scores.stream().filter(s -> s.structurallyValid() != null).toList();
		Ratio structural = Ratio.of(
				structurallyChecked.stream().filter(s -> Boolean.TRUE.equals(s.structurallyValid())).count(),
				structurallyChecked.size());
		Ratio linkage = sum(scores, CaseScore::testableCriteriaWithScenarios, CaseScore::testableCriteria);
		Ratio traceable = sum(scores, CaseScore::confirmedFactsWithSources, CaseScore::confirmedFacts);
		int unsupported = scores.stream().mapToInt(s -> s.unsupportedConfirmedClaims().size()).sum();
		List<Long> durations = completed.stream().map(CaseScore::durationMs).filter(Objects::nonNull).sorted().toList();
		// unknown, never a partial sum: null if the usage of any run is not completely known
		long unknownTokens = scores.stream().filter(s -> s.totalTokens() == null).count();
		Long tokens = scores.isEmpty() || unknownTokens > 0 ? null
				: scores.stream().mapToLong(s -> Objects.requireNonNull(s.totalTokens())).sum();

		List<TargetResult> targets = List.of(
				atLeast("Detection of predefined ambiguities (keyword proxy)", ambiguities, 80),
				atLeast("Structural validity of produced reports", structural, 100),
				atLeast("Traceability of confirmed facts", traceable, 100),
				atLeast("Test linkage of testable acceptance criteria", linkage, 100),
				new TargetResult("Unsupported claims presented as confirmed business rules", "0",
						scores.isEmpty() ? "–" : String.valueOf(unsupported),
						scores.isEmpty() ? Verdict.NOT_MEASURED : unsupported == 0 ? Verdict.MET : Verdict.NOT_MET));

		return new EvaluationSummary(model, scores.size(),
				count(scores, CaseScore::outcomeAsExpected), ambiguities,
				sum(scores, s -> s.foundFacts().size(), s -> s.foundFacts().size() + s.missingFacts().size()),
				sum(scores, s -> s.citedRequiredSources().size(),
						s -> s.citedRequiredSources().size() + s.missingRequiredSources().size()),
				sum(scores, CaseScore::validAgentOutputs, CaseScore::receivedAgentOutputs), structural, linkage, traceable,
				unsupported, durations.isEmpty() ? null : durations.get((durations.size() - 1) / 2),
				durations.isEmpty() ? null : durations.getLast(), tokens, (int) unknownTokens, targets);
	}

	static String format(Ratio ratio) {
		return ratio.total() == 0 ? "– (0 of 0)"
				: ratio.percent().stripTrailingZeros().toPlainString() + " % (" + ratio.count() + " of " + ratio.total() + ")";
	}

	private static TargetResult atLeast(String target, Ratio measured, int percent) {
		Verdict verdict = measured.total() == 0 ? Verdict.NOT_MEASURED
				// exact comparison, not the rounded percent
				: (long) measured.count() * 100 >= (long) percent * measured.total() ? Verdict.MET : Verdict.NOT_MET;
		return new TargetResult(target, (percent == 100 ? "" : "≥ ") + percent + " %", format(measured), verdict);
	}

	private static Ratio sum(List<CaseScore> scores, ToIntFunction<CaseScore> count, ToIntFunction<CaseScore> total) {
		return Ratio.of(scores.stream().mapToInt(count).sum(), scores.stream().mapToInt(total).sum());
	}

	private static Ratio count(List<CaseScore> scores, Predicate<CaseScore> predicate) {
		return Ratio.of(scores.stream().filter(predicate).count(), scores.size());
	}

}
