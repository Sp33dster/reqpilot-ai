package com.reqpilot.reqpilot_ai.analysis;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.Objects;

/**
 * A successfully completed workflow stage.
 *
 * @param agent name of the agent that ran the stage, e.g. {@code context-discovery}
 * @param promptVersion prompt template version used, e.g. {@code context-discovery/v1}
 * @param durationMs wall-clock time of the stage including the LLM call
 */
public record StageExecution(AnalysisStage stage, String agent, String promptVersion, long durationMs) {

	public StageExecution {
		Objects.requireNonNull(stage, "stage must not be null");
		requireText(agent, "agent");
		requireText(promptVersion, "promptVersion");
		if (durationMs < 0) {
			throw new IllegalArgumentException("durationMs must not be negative");
		}
	}

}
