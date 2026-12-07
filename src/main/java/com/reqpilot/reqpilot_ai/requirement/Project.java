package com.reqpilot.reqpilot_ai.requirement;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import org.jspecify.annotations.Nullable;

/**
 * A software project whose requirements are analysed, e.g. {@code ECOMMERCE}.
 *
 * @param id database identifier
 * @param key stable business key, upper case
 */
public record Project(long id, String key, String name, @Nullable String description) {

	public Project {
		requireText(key, "key");
		requireText(name, "name");
	}

}
