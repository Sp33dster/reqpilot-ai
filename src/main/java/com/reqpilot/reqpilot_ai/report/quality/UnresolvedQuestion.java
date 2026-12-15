package com.reqpilot.reqpilot_ai.report.quality;

import java.util.List;

/**
 * An open question of the analysis, listed by the quality gate so that none is hidden.
 *
 * @param kind who raised it: {@code BUSINESS} ({@code Q-n}), {@code TECHNICAL} ({@code TQ-nnn}) or
 * {@code REVIEW} ({@code RQ-nnn}, a business question of the Quality Reviewer)
 * @param blocking true if it blocks an acceptance criterion or a major review finding depends on it
 * @param blockedCriterionIds criteria that cannot be specified or tested until it is answered
 * @param reviewIssueIds Quality Reviewer findings that name it
 */
public record UnresolvedQuestion(String id, Kind kind, boolean blocking, List<String> blockedCriterionIds,
		List<String> reviewIssueIds) {

	public UnresolvedQuestion {
		blockedCriterionIds = List.copyOf(blockedCriterionIds);
		reviewIssueIds = List.copyOf(reviewIssueIds);
	}

	public enum Kind {

		BUSINESS, TECHNICAL, REVIEW

	}

}
