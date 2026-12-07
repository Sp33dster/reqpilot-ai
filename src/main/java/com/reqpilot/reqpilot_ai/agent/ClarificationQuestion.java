package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * A question that must be answered by the business because the sources do not define the
 * answer, e.g. "How many points does a customer earn per currency unit spent?".
 * Produced by an agent: it is generated content, never a confirmed fact.
 *
 * @param id identifier unique within one analysis, e.g. {@code Q-1}
 * @param rationale why the answer is needed (what cannot be specified without it)
 * @param relatedSources existing requirements the question refers to; may be empty when the
 * gap is about something no source mentions
 */
public record ClarificationQuestion(String id, String question, String rationale, List<SourceReference> relatedSources) {

	public ClarificationQuestion {
		requireText(id, "id");
		requireText(question, "question");
		requireText(rationale, "rationale");
		relatedSources = List.copyOf(relatedSources);
	}

}
