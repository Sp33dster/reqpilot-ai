package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;
import java.util.regex.Pattern;

/**
 * An edge case identified for the feature.
 *
 * @param id report-scoped identifier, e.g. {@code EC-001}
 * @param relatedCriterionIds acceptance criteria it concerns
 * @param scenarioIds test scenarios covering it; empty if it is not covered yet
 */
public record EdgeCase(String id, String description, List<String> relatedCriterionIds, List<String> scenarioIds) {

	public static final Pattern ID_FORMAT = Pattern.compile("EC-\\d{3}");

	public EdgeCase {
		BusinessRequirement.requireId(id, ID_FORMAT);
		requireText(description, "description");
		relatedCriterionIds = List.copyOf(relatedCriterionIds);
		scenarioIds = List.copyOf(scenarioIds);
	}

}
