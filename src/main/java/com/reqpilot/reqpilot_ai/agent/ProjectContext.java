package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import org.jspecify.annotations.Nullable;

/**
 * The project and feature area an analysis is about, as stored in the database
 * (never model-generated).
 */
public record ProjectContext(String projectKey, String projectName, @Nullable String projectDescription,
		String featureAreaCode, String featureAreaName, @Nullable String featureAreaDescription) {

	public ProjectContext {
		requireText(projectKey, "projectKey");
		requireText(projectName, "projectName");
		requireText(featureAreaCode, "featureAreaCode");
		requireText(featureAreaName, "featureAreaName");
	}

}
