package com.reqpilot.reqpilot_ai.analysis;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;

/**
 * Result of a completed three-stage analysis. The typed outputs are nested: the
 * {@link TechnicalSpecification} contains the {@link RequirementSpecification} it was derived from,
 * which contains the {@link RequirementContext}; nothing else is handed between the stages.
 *
 * @param analysisId generated per request; also the correlation id in logs and error responses
 * @param stages completed stages in execution order
 */
public record AnalysisResult(UUID analysisId, Instant startedAt, Instant finishedAt, List<StageExecution> stages,
		TechnicalSpecification technicalSpecification) {

	public AnalysisResult {
		Objects.requireNonNull(analysisId, "analysisId must not be null");
		Objects.requireNonNull(startedAt, "startedAt must not be null");
		Objects.requireNonNull(finishedAt, "finishedAt must not be null");
		Objects.requireNonNull(technicalSpecification, "technicalSpecification must not be null");
		stages = List.copyOf(stages);
	}

	public RequirementSpecification requirementSpecification() {
		return technicalSpecification.specification();
	}

	public RequirementContext requirementContext() {
		return technicalSpecification.specification().context();
	}

}
