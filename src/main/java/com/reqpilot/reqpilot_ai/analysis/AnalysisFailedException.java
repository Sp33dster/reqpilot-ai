package com.reqpilot.reqpilot_ai.analysis;

import java.util.List;
import java.util.UUID;

/**
 * A workflow stage failed; no later stage was run. The cause is the agent's exception (e.g.
 * {@code RequirementNotFoundException}, {@code AgentOutputValidationException},
 * {@code LlmGatewayException}); none of them carries prompts, model output or provider bodies.
 */
public class AnalysisFailedException extends RuntimeException {

	private final UUID analysisId;

	private final AnalysisStage failedStage;

	private final List<StageExecution> completedStages;

	public AnalysisFailedException(UUID analysisId, AnalysisStage failedStage, List<StageExecution> completedStages,
			RuntimeException cause) {
		super("Analysis " + analysisId + " failed at stage " + failedStage + ": " + cause.getClass().getSimpleName(),
				cause);
		this.analysisId = analysisId;
		this.failedStage = failedStage;
		this.completedStages = List.copyOf(completedStages);
	}

	public UUID getAnalysisId() {
		return analysisId;
	}

	public AnalysisStage getFailedStage() {
		return failedStage;
	}

	public List<StageExecution> getCompletedStages() {
		return completedStages;
	}

}
