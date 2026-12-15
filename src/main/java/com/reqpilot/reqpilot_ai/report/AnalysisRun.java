package com.reqpilot.reqpilot_ai.report;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.ReportStatus;
import org.jspecify.annotations.Nullable;

/**
 * A persisted analysis run: request, execution state, stage metrics and, if it failed, a
 * sanitized failure. The report of a completed run is stored separately (canonical JSON).
 *
 * @param reportStatus set exactly when the execution {@code COMPLETED}
 * @param modelIds models that answered, chat and embedding, in first-use order
 * @param promptVersions prompt versions of the completed stages, in stage order
 * @param stages completed stages with duration, models and optional token counts
 * @param failure set exactly when the execution {@code FAILED}
 * @param startedAt when the agents started; {@code null} while {@code PENDING}
 * @param completedAt when the run completed or failed
 * @param durationMs from {@code startedAt} to {@code completedAt}: the workflow duration
 */
public record AnalysisRun(UUID analysisId, String projectId, String featureArea, String featureBrief,
		ExecutionStatus executionStatus, @Nullable ReportStatus reportStatus, List<String> modelIds,
		List<String> promptVersions, List<StageExecution> stages, @Nullable AnalysisFailure failure, Instant createdAt,
		@Nullable Instant startedAt, @Nullable Instant completedAt, @Nullable Long durationMs) {

	public AnalysisRun {
		Objects.requireNonNull(analysisId, "analysisId must not be null");
		Objects.requireNonNull(executionStatus, "executionStatus must not be null");
		modelIds = List.copyOf(modelIds);
		promptVersions = List.copyOf(promptVersions);
		stages = List.copyOf(stages);
	}

}
