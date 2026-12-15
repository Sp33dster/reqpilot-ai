package com.reqpilot.reqpilot_ai.analysis;

/**
 * State of an analysis run as a technical execution, independent of the quality of its report
 * ({@code ReportStatus}). Analyses run synchronously today, so a response carries either
 * {@link #COMPLETED} (with a report) or {@link #FAILED} (problem details, no report);
 * {@link #PENDING} and {@link #RUNNING} are for persisted and asynchronous runs (P0.9, P1.2).
 */
public enum ExecutionStatus {

	/** Accepted, not started. */
	PENDING,

	/** Agents are running. */
	RUNNING,

	/** All required stages finished and a structurally valid report was produced. */
	COMPLETED,

	/**
	 * A technical failure occurred (LLM call, rejected agent output, unexpected error) or no
	 * structurally valid report could be produced. Not a report status.
	 */
	FAILED

}
