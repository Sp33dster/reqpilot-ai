package com.reqpilot.reqpilot_ai.agent.review;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Raw model answer of the Quality Reviewer Agent: the JSON structure requested from the LLM.
 * Untrusted and unvalidated; every field may be missing. It has no field for requirements,
 * criteria or scenarios: the reviewer can report on them, never replace them. Public only because
 * the LLM adapter maps JSON onto it.
 */
public record QualityReviewResponse(@Nullable List<Issue> issues, @Nullable List<Question> unresolvedQuestions) {

	public record Issue(@Nullable String id, @Nullable String dimension, @Nullable String severity,
			@Nullable String kind, @Nullable List<String> affectedArtifactIds, @Nullable List<String> supportingSourceIds,
			@Nullable List<String> questionIds, @Nullable String explanation, @Nullable String recommendedAction) {
	}

	public record Question(@Nullable String id, @Nullable String question, @Nullable String rationale,
			@Nullable List<String> relatedArtifactIds) {
	}

}
