package com.reqpilot.reqpilot_ai.report.quality;

import java.util.List;
import java.util.Objects;

import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.ReportStatus;
import org.jspecify.annotations.Nullable;

/**
 * Decides execution and report status from the quality gate issues, in Java. Precedence:
 * <ol>
 * <li>a {@code STRUCTURE} issue: no usable report → execution {@code FAILED}, no report status;</li>
 * <li>an {@code ARTIFACT_QUALITY} issue → {@code REVISION_REQUIRED};</li>
 * <li>a {@code BUSINESS_DECISION} or {@code REVIEW_MISSING} issue → {@code NEEDS_CLARIFICATION} (a
 * reviewer outage is no artifact defect, but blocks {@code READY_FOR_REVIEW});</li>
 * <li>otherwise → {@code READY_FOR_REVIEW}.</li>
 * </ol>
 * {@code ADVISORY} issues never change the status. Technical failures of the agents never reach
 * the resolver: they fail the execution earlier. Every status still requires human review.
 */
public final class ReportStatusResolver {

	private ReportStatusResolver() {
	}

	/**
	 * @param reportStatus {@code null} exactly when the execution failed
	 */
	public record Resolution(ExecutionStatus executionStatus, @Nullable ReportStatus reportStatus) {

		public Resolution {
			Objects.requireNonNull(executionStatus, "executionStatus must not be null");
			if ((executionStatus == ExecutionStatus.COMPLETED) != (reportStatus != null)) {
				throw new IllegalArgumentException("a report status exists exactly for a completed execution");
			}
		}

	}

	public static Resolution resolve(List<ValidationIssue> issues) {
		if (has(issues, ValidationIssue.Category.STRUCTURE)) {
			return new Resolution(ExecutionStatus.FAILED, null);
		}
		if (has(issues, ValidationIssue.Category.ARTIFACT_QUALITY)) {
			return new Resolution(ExecutionStatus.COMPLETED, ReportStatus.REVISION_REQUIRED);
		}
		if (has(issues, ValidationIssue.Category.BUSINESS_DECISION)
				|| has(issues, ValidationIssue.Category.REVIEW_MISSING)) {
			return new Resolution(ExecutionStatus.COMPLETED, ReportStatus.NEEDS_CLARIFICATION);
		}
		return new Resolution(ExecutionStatus.COMPLETED, ReportStatus.READY_FOR_REVIEW);
	}

	private static boolean has(List<ValidationIssue> issues, ValidationIssue.Category category) {
		return issues.stream().anyMatch(issue -> issue.category() == category);
	}

}
