package com.reqpilot.reqpilot_ai.agent.discovery;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Raw model answer of the Context Discovery Agent: the JSON structure requested from the LLM.
 * Untrusted and unvalidated; every field may be missing. Ids of the output items are assigned
 * by Java, not by the model. Public only because the LLM adapter maps JSON onto it.
 */
public record ContextDiscoveryResponse(@Nullable List<Fact> confirmedFacts, @Nullable List<Gap> knowledgeGaps,
		@Nullable List<AssumptionItem> assumptions, @Nullable List<Question> clarificationQuestions) {

	public record Fact(@Nullable String statement, @Nullable List<String> sourceIds, @Nullable String quote) {
	}

	public record Gap(@Nullable String description, @Nullable List<String> relatedSourceIds) {
	}

	public record AssumptionItem(@Nullable String statement, @Nullable String rationale,
			@Nullable List<String> basedOnSourceIds) {
	}

	public record Question(@Nullable String question, @Nullable String rationale,
			@Nullable List<String> relatedSourceIds) {
	}

}
