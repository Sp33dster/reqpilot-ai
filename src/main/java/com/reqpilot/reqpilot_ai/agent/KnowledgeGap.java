package com.reqpilot.reqpilot_ai.agent;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.List;

import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference;

/**
 * Business information needed for the feature that no confirmed source defines,
 * e.g. "The loyalty points earning rate is not defined."
 *
 * @param id identifier unique within one analysis, e.g. {@code G-1}
 * @param relatedSources sources touching the topic; may be empty
 */
public record KnowledgeGap(String id, String description, List<SourceReference> relatedSources) {

	public KnowledgeGap {
		requireText(id, "id");
		requireText(description, "description");
		relatedSources = List.copyOf(relatedSources);
	}

}
