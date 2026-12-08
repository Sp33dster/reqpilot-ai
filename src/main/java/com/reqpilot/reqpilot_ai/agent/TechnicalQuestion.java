package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;
import java.util.regex.Pattern;

/**
 * A question for the technical team (or the business, about technical behaviour) raised while
 * specifying tests, e.g. how concurrent redemptions must be handled.
 *
 * @param id report-scoped identifier, e.g. {@code TQ-001}
 * @param relatedCriterionIds acceptance criteria the question concerns
 */
public record TechnicalQuestion(String id, String question, String rationale, List<String> relatedCriterionIds) {

	public static final Pattern ID_FORMAT = Pattern.compile("TQ-\\d{3}");

	public TechnicalQuestion {
		BusinessRequirement.requireId(id, ID_FORMAT);
		requireText(question, "question");
		requireText(rationale, "rationale");
		relatedCriterionIds = List.copyOf(relatedCriterionIds);
	}

}
