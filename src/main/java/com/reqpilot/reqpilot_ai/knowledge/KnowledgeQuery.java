package com.reqpilot.reqpilot_ai.knowledge;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

/**
 * A similarity search request. Retrieval is always restricted to one project; the number of
 * results and the document types searched are configured in the knowledge module
 * ({@code reqpilot.knowledge.retrieval.*}).
 *
 * @param projectKey project whose documents are searched, e.g. {@code ECOMMERCE}
 * @param text text whose meaning is searched for, e.g. a feature brief
 */
public record KnowledgeQuery(String projectKey, String text) {

	public KnowledgeQuery {
		requireText(projectKey, "projectKey");
		requireText(text, "text");
	}

}
