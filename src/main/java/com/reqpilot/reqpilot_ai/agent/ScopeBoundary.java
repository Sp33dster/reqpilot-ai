package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.Objects;

/**
 * What the specified feature explicitly includes or excludes.
 */
public record ScopeBoundary(Kind kind, String description, Grounding grounding) {

	public ScopeBoundary {
		Objects.requireNonNull(kind, "kind must not be null");
		requireText(description, "description");
		Objects.requireNonNull(grounding, "grounding must not be null");
	}

	public enum Kind {

		IN_SCOPE, OUT_OF_SCOPE

	}

}
