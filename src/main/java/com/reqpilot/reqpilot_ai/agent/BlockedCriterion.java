package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;

/**
 * An acceptance criterion whose expected behaviour cannot be fully specified for testing until
 * open questions are answered.
 *
 * @param questionIds the blocking questions (business {@code Q-n} or technical {@code TQ-n}), at least one
 */
public record BlockedCriterion(String acceptanceCriterionId, List<String> questionIds, String reason) {

	public BlockedCriterion {
		BusinessRequirement.requireId(acceptanceCriterionId, GeneratedAcceptanceCriterion.ID_FORMAT);
		questionIds = List.copyOf(questionIds);
		if (questionIds.isEmpty()) {
			throw new IllegalArgumentException("a blocked criterion needs at least one blocking question");
		}
		requireText(reason, "reason");
	}

}
