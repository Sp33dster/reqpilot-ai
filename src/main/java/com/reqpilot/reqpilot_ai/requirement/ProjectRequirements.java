package com.reqpilot.reqpilot_ai.requirement;

import java.util.List;
import java.util.Objects;

/**
 * The existing requirements of one project, seen from a focus feature area: every user story of the project, split
 * into the stories of the focus feature area and the stories of other areas, which may still
 * be relevant (e.g. refunds in PAYMENT for a LOYALTY feature).
 *
 * <p>Contains only human-written requirements; AI-generated content is never part of it.
 */
public record ProjectRequirements(Project project, FeatureArea focusArea, List<UserStory> focusAreaStories,
		List<UserStory> otherStories) {

	public ProjectRequirements {
		Objects.requireNonNull(project, "project must not be null");
		Objects.requireNonNull(focusArea, "focusArea must not be null");
		if (focusArea.projectId() != project.id()) {
			throw new IllegalArgumentException("focus area " + focusArea.code() + " does not belong to project "
					+ project.key());
		}
		focusAreaStories = List.copyOf(focusAreaStories);
		otherStories = List.copyOf(otherStories);
		if (focusAreaStories.stream().anyMatch(story -> !story.featureAreaCode().equals(focusArea.code()))) {
			throw new IllegalArgumentException("focusAreaStories must all belong to " + focusArea.code());
		}
		if (otherStories.stream().anyMatch(story -> story.featureAreaCode().equals(focusArea.code()))) {
			throw new IllegalArgumentException("otherStories must not belong to " + focusArea.code());
		}
	}

}
