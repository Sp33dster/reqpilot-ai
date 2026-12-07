package com.reqpilot.reqpilot_ai.requirement;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * An acceptance criterion of an existing user story.
 *
 * @param userStoryKey key of the owning story, e.g. {@code US-LOY-01}
 * @param position 1-based order within the story
 */
public record AcceptanceCriterion(long id, long userStoryId, String userStoryKey, int position, String description) {

	public AcceptanceCriterion {
		requireText(userStoryKey, "userStoryKey");
		requireText(description, "description");
		if (position < 1) {
			throw new IllegalArgumentException("position must be positive");
		}
	}

	/** Stable business key, e.g. {@code US-LOY-01-AC1}. */
	public String key() {
		return userStoryKey + "-AC" + position;
	}

	public SourceReference sourceReference() {
		return SourceReference.acceptanceCriterion(key());
	}

}
