package com.reqpilot.reqpilot_ai.shared.llm;

import java.util.List;

import org.jspecify.annotations.Nullable;

/**
 * Model calls of one unit of work (e.g. a workflow stage): which models answered and how many
 * tokens they used. Token metadata is optional: providers may omit it. A token count is
 * {@code null} (unknown) when no chat call was made or when any chat call did not report it, so a
 * sum is never silently too small.
 *
 * @param chatCalls completed chat calls
 * @param models model ids reported by the provider (or the configured deployment), chat and
 * embedding, in first-use order
 */
public record LlmUsage(int chatCalls, List<String> models, @Nullable Long promptTokens,
		@Nullable Long completionTokens, @Nullable Long totalTokens) {

	public static final LlmUsage NONE = new LlmUsage(0, List.of(), null, null, null);

	public LlmUsage {
		if (chatCalls < 0) {
			throw new IllegalArgumentException("chatCalls must not be negative");
		}
		models = List.copyOf(models);
	}

}
