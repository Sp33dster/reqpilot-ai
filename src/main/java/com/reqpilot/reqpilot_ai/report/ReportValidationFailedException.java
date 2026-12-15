package com.reqpilot.reqpilot_ai.report;

import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;

/**
 * The agents completed, but the quality gate found the assembled report structurally unusable
 * (missing required fields, duplicate ids): the execution fails and no report is returned. Issue
 * messages name ids and fields only.
 */
public class ReportValidationFailedException extends RuntimeException {

	private final UUID analysisId;

	private final List<ValidationIssue> issues;

	public ReportValidationFailedException(UUID analysisId, List<ValidationIssue> issues) {
		super("Report of analysis " + analysisId + " is structurally invalid: " + issues.size() + " issues");
		this.analysisId = analysisId;
		this.issues = List.copyOf(issues);
	}

	public UUID getAnalysisId() {
		return analysisId;
	}

	public List<ValidationIssue> getIssues() {
		return issues;
	}

}
