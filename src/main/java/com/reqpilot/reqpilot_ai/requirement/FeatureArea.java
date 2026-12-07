package com.reqpilot.reqpilot_ai.requirement;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import org.jspecify.annotations.Nullable;

/**
 * A functional area of a project, e.g. {@code CHECKOUT}, {@code PAYMENT} or {@code LOYALTY}.
 * Feature areas are data, not an enum: each project defines its own.
 *
 * @param code stable code, unique within the project
 */
public record FeatureArea(long id, long projectId, String code, String name, @Nullable String description) {

	public FeatureArea {
		requireText(code, "code");
		requireText(name, "name");
	}

}
