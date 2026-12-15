package com.reqpilot.reqpilot_ai.analysis;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.Objects;

import com.reqpilot.reqpilot_ai.shared.llm.LlmUsage;

/**
 * A successfully completed workflow stage.
 *
 * @param agent name of the agent that ran the stage, e.g. {@code context-discovery}
 * @param promptVersion prompt template version used, e.g. {@code context-discovery/v1}
 * @param durationMs wall-clock time of the stage including the LLM call
 * @param usage models and (optional) token counts of the stage's model calls
 */
public record StageExecution(AnalysisStage stage, String agent, String promptVersion, long durationMs,
		LlmUsage usage) {

	/** A stage without recorded model usage. */
	public StageExecution(AnalysisStage stage, String agent, String promptVersion, long durationMs) {
		this(stage, agent, promptVersion, durationMs, LlmUsage.NONE);
	}

	public StageExecution {
		Objects.requireNonNull(stage, "stage must not be null");
		requireText(agent, "agent");
		requireText(promptVersion, "promptVersion");
		Objects.requireNonNull(usage, "usage must not be null");
		if (durationMs < 0) {
			throw new IllegalArgumentException("durationMs must not be negative");
		}
	}

}
