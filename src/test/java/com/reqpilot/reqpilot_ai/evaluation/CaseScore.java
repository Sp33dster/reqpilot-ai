package com.reqpilot.reqpilot_ai.evaluation;

import java.util.List;

import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.evaluation.GoldenDataset.Category;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.ReportStatus;
import org.jspecify.annotations.Nullable;

/**
 * Deterministic measurements of one golden case. Counts, ids and durations only, never model text.
 *
 * @param outcomeAsExpected execution status, failure type and (where defined) report status as expected
 * @param receivedAgentOutputs structured agent outputs received from the model (failed calls excluded)
 * @param validAgentOutputs of those, outputs accepted by validation on the first and only attempt
 * @param structurallyValid {@code true} for a report without structural issues, {@code false} if the
 * report failed structural validation, {@code null} if no report was produced for another reason
 * @param unsupportedConfirmedClaims ids of forbidden claims found among confirmed facts and
 * source-grounded requirements, and codes of unsupported-fact findings of the quality gate
 * @param promptTokens tokens as reported by the provider; {@code null} if any call did not report them
 * @param evaluationError exception type if the case ended with an unexpected exception (scored from the stored run)
 */
record CaseScore(String caseId, Category category, ExecutionStatus executionStatus, @Nullable ReportStatus reportStatus,
		@Nullable String failureType, boolean outcomeAsExpected, List<String> detectedAmbiguities,
		List<String> missedAmbiguities, List<String> foundFacts, List<String> missingFacts,
		List<String> citedRequiredSources, List<String> missingRequiredSources, int receivedAgentOutputs,
		int validAgentOutputs, @Nullable Boolean structurallyValid, int acceptanceCriteria, int testableCriteria,
		int testableCriteriaWithScenarios, int confirmedFacts, int confirmedFactsWithSources,
		List<String> unsupportedConfirmedClaims, @Nullable Long durationMs, List<StageLatency> stages, int chatCalls,
		@Nullable Long promptTokens, @Nullable Long completionTokens, @Nullable Long totalTokens,
		List<String> modelIds, List<String> promptVersions, @Nullable String evaluationError) {

	record StageLatency(String stage, String agent, String promptVersion, long durationMs, @Nullable Long totalTokens) {
	}

	/** The same score, marked with an error of the evaluation itself (unexpected exception type). */
	CaseScore withEvaluationError(String error) {
		return new CaseScore(caseId, category, executionStatus, reportStatus, failureType, false, detectedAmbiguities,
				missedAmbiguities, foundFacts, missingFacts, citedRequiredSources, missingRequiredSources,
				receivedAgentOutputs, validAgentOutputs, structurallyValid, acceptanceCriteria, testableCriteria,
				testableCriteriaWithScenarios, confirmedFacts, confirmedFactsWithSources, unsupportedConfirmedClaims,
				durationMs, stages, chatCalls, promptTokens, completionTokens, totalTokens, modelIds, promptVersions,
				error);
	}

}
