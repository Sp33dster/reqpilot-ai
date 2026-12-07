package com.reqpilot.reqpilot_ai.agent.analyst;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Raw model answer of the Business Analyst Agent: the JSON structure requested from the LLM.
 * Untrusted and unvalidated; every field may be missing. Public only because the LLM adapter maps
 * JSON onto it. {@code basis} is {@code SOURCE_GROUNDED} or {@code PROPOSED}.
 */
public record BusinessAnalystResponse(@Nullable List<Requirement> businessRequirements,
		@Nullable List<Story> userStories, @Nullable List<Criterion> acceptanceCriteria,
		@Nullable List<Scope> scopeBoundaries, @Nullable List<NewAssumption> additionalAssumptions,
		@Nullable List<NewQuestion> additionalQuestions) {

	public record Requirement(@Nullable String id, @Nullable String statement, @Nullable String basis,
			@Nullable List<String> factIds, @Nullable List<String> sourceIds, @Nullable List<String> assumptionIds,
			@Nullable List<String> questionIds) {
	}

	public record Story(@Nullable String id, @Nullable String businessRequirementId, @Nullable String role,
			@Nullable String capability, @Nullable String benefit, @Nullable String basis,
			@Nullable List<String> factIds, @Nullable List<String> sourceIds, @Nullable List<String> assumptionIds,
			@Nullable List<String> questionIds) {
	}

	public record Criterion(@Nullable String id, @Nullable String userStoryId, @Nullable String given,
			@Nullable String when, @Nullable String then, @Nullable String basis, @Nullable List<String> factIds,
			@Nullable List<String> sourceIds, @Nullable List<String> assumptionIds,
			@Nullable List<String> questionIds) {
	}

	public record Scope(@Nullable String kind, @Nullable String description, @Nullable String basis,
			@Nullable List<String> factIds, @Nullable List<String> sourceIds, @Nullable List<String> assumptionIds,
			@Nullable List<String> questionIds) {
	}

	public record NewAssumption(@Nullable String id, @Nullable String statement, @Nullable String rationale,
			@Nullable List<String> basedOnSourceIds) {
	}

	public record NewQuestion(@Nullable String id, @Nullable String question, @Nullable String rationale,
			@Nullable List<String> relatedSourceIds) {
	}

}
