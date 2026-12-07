package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A generated, testable acceptance criterion of a {@link GeneratedUserStory}, in Given/When/Then form.
 *
 * @param id report-scoped identifier, e.g. {@code AC-001}
 * @param userStoryId the story it belongs to
 * @param given precondition, without "Given"
 * @param when action or event, without "When"
 * @param then observable outcome, without "Then"
 */
public record GeneratedAcceptanceCriterion(String id, String userStoryId, String given, String when, String then,
		Grounding grounding) {

	public static final Pattern ID_FORMAT = Pattern.compile("AC-\\d{3}");

	public GeneratedAcceptanceCriterion {
		BusinessRequirement.requireId(id, ID_FORMAT);
		BusinessRequirement.requireId(userStoryId, GeneratedUserStory.ID_FORMAT);
		requireText(given, "given");
		requireText(when, "when");
		requireText(then, "then");
		Objects.requireNonNull(grounding, "grounding must not be null");
	}

	public String text() {
		return "Given " + given + ", when " + when + ", then " + then + ".";
	}

}
