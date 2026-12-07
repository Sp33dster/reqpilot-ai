package com.reqpilot.reqpilot_ai.requirement;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;
import java.util.Objects;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * An existing, human-written user story with its acceptance criteria.
 *
 * @param key stable business key, unique within the project, e.g. {@code US-LOY-01}
 * @param featureAreaCode code of the story's feature area, e.g. {@code LOYALTY}
 * @param acceptanceCriteria ordered by position; immutable
 */
public record UserStory(long id, long projectId, String key, String featureAreaCode, String title, String description,
		UserStoryStatus status, List<AcceptanceCriterion> acceptanceCriteria) {

	public UserStory {
		requireText(key, "key");
		requireText(featureAreaCode, "featureAreaCode");
		requireText(title, "title");
		requireText(description, "description");
		Objects.requireNonNull(status, "status must not be null");
		acceptanceCriteria = List.copyOf(acceptanceCriteria);
		for (AcceptanceCriterion criterion : acceptanceCriteria) {
			if (!criterion.userStoryKey().equals(key)) {
				throw new IllegalArgumentException(
						"acceptance criterion " + criterion.key() + " does not belong to story " + key);
			}
		}
	}

	public boolean isConfirmed() {
		return status == UserStoryStatus.CONFIRMED;
	}

	public SourceReference sourceReference() {
		return SourceReference.userStory(key);
	}

}
