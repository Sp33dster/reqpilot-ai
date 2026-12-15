package com.reqpilot.reqpilot_ai.report;

import java.util.UUID;

import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;

/** The run exists, but has no report: it failed or has not completed. */
public class ReportNotAvailableException extends RuntimeException {

	private final UUID analysisId;

	private final ExecutionStatus executionStatus;

	public ReportNotAvailableException(UUID analysisId, ExecutionStatus executionStatus) {
		super("Analysis " + analysisId + " has no report (execution " + executionStatus + ")");
		this.analysisId = analysisId;
		this.executionStatus = executionStatus;
	}

	public UUID getAnalysisId() {
		return analysisId;
	}

	public ExecutionStatus getExecutionStatus() {
		return executionStatus;
	}

}
