package com.reqpilot.reqpilot_ai.agent.qa;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Raw model answer of the Technical &amp; QA Agent: the JSON structure requested from the LLM.
 * Untrusted and unvalidated; every field may be missing. Public only because the LLM adapter maps
 * JSON onto it.
 */
public record TechnicalQaResponse(@Nullable List<Scenario> testScenarios,
		@Nullable List<BlockedCriterionItem> blockedCriteria, @Nullable List<Risk> technicalRisks,
		@Nullable List<EdgeCaseItem> edgeCases, @Nullable List<Question> technicalQuestions) {

	public record Scenario(@Nullable String id, @Nullable String acceptanceCriterionId, @Nullable String type,
			@Nullable String title, @Nullable String given, @Nullable String when, @Nullable String then,
			@Nullable List<String> pendingQuestionIds) {
	}

	public record BlockedCriterionItem(@Nullable String acceptanceCriterionId, @Nullable List<String> questionIds,
			@Nullable String reason) {
	}

	public record Risk(@Nullable String id, @Nullable String description, @Nullable String severity,
			@Nullable String recommendation, @Nullable List<String> relatedCriterionIds,
			@Nullable List<String> questionIds) {
	}

	public record EdgeCaseItem(@Nullable String id, @Nullable String description,
			@Nullable List<String> relatedCriterionIds, @Nullable List<String> scenarioIds) {
	}

	public record Question(@Nullable String id, @Nullable String question, @Nullable String rationale,
			@Nullable List<String> relatedCriterionIds) {
	}

}
