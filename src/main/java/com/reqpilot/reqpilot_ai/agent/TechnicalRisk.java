package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

import org.jspecify.annotations.Nullable;

/**
 * A technical risk identified by the agent: an assessment, not a fact and not a requirement.
 *
 * @param id report-scoped identifier, e.g. {@code TR-001}
 * @param recommendation a non-binding technical recommendation to reduce the risk; never a
 * confirmed business requirement and never a mandated architecture
 * @param relatedCriterionIds acceptance criteria affected by the risk
 * @param questionIds open questions that make the risk uncertain
 */
public record TechnicalRisk(String id, String description, Severity severity, @Nullable String recommendation,
		List<String> relatedCriterionIds, List<String> questionIds) {

	public static final Pattern ID_FORMAT = Pattern.compile("TR-\\d{3}");

	public TechnicalRisk {
		BusinessRequirement.requireId(id, ID_FORMAT);
		requireText(description, "description");
		Objects.requireNonNull(severity, "severity must not be null");
		if (recommendation != null && recommendation.isBlank()) {
			recommendation = null;
		}
		relatedCriterionIds = List.copyOf(relatedCriterionIds);
		questionIds = List.copyOf(questionIds);
	}

	public enum Severity {

		LOW, MEDIUM, HIGH

	}

}
