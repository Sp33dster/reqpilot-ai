package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A generated user story, kept apart from the project's existing stories
 * ({@code requirement.UserStory}).
 *
 * @param id report-scoped identifier, e.g. {@code US-001}
 * @param businessRequirementId the business requirement the story implements
 * @param role who wants it, with its article and without "As", e.g. "a loyalty member"
 * @param capability what is wanted, without "I want"
 * @param benefit the business value, without "so that"
 */
public record GeneratedUserStory(String id, String businessRequirementId, String role, String capability,
		String benefit, Grounding grounding) {

	public static final Pattern ID_FORMAT = Pattern.compile("US-\\d{3}");

	public GeneratedUserStory {
		BusinessRequirement.requireId(id, ID_FORMAT);
		BusinessRequirement.requireId(businessRequirementId, BusinessRequirement.ID_FORMAT);
		requireText(role, "role");
		requireText(capability, "capability");
		requireText(benefit, "benefit");
		Objects.requireNonNull(grounding, "grounding must not be null");
	}

	/** The story in the standard format "As a [role], I want [capability], so that [benefit]." */
	public String text() {
		return "As " + role + ", I want " + capability + ", so that " + benefit + ".";
	}

}
