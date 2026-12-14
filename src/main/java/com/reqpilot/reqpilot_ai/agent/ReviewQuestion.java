package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;
import java.util.regex.Pattern;

/**
 * An unresolved business question identified by the Quality Reviewer that none of the earlier
 * questions covers. Generated content, never a decision.
 *
 * @param id report-scoped identifier, e.g. {@code RQ-001}
 * @param rationale what cannot be specified or verified without the answer
 * @param relatedArtifactIds generated items that depend on the answer
 */
public record ReviewQuestion(String id, String question, String rationale, List<String> relatedArtifactIds) {

	public static final Pattern ID_FORMAT = Pattern.compile("RQ-\\d{3}");

	public ReviewQuestion {
		BusinessRequirement.requireId(id, ID_FORMAT);
		requireText(question, "question");
		requireText(rationale, "rationale");
		relatedArtifactIds = List.copyOf(relatedArtifactIds);
	}

}
