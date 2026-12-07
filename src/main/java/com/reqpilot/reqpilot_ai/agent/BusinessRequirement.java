package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * A generated business requirement (not stored in the requirements database).
 *
 * @param id report-scoped identifier, e.g. {@code BR-001}
 */
public record BusinessRequirement(String id, String statement, Grounding grounding) {

	public static final Pattern ID_FORMAT = Pattern.compile("BR-\\d{3}");

	public BusinessRequirement {
		requireId(id, ID_FORMAT);
		requireText(statement, "statement");
		Objects.requireNonNull(grounding, "grounding must not be null");
	}

	static void requireId(String id, Pattern format) {
		if (id == null || !format.matcher(id).matches()) {
			throw new IllegalArgumentException("id must match " + format.pattern());
		}
	}

}
