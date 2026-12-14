package com.reqpilot.reqpilot_ai.agent;

import java.util.List;

/**
 * Extension point for evidence beyond the project's user stories. Implemented by
 * {@code discovery.KnowledgeContextProvider}: knowledge document chunks retrieved by similarity
 * search (RAG).
 *
 * <p>Returned sources need ids that are unique across all sources of an analysis, and are
 * treated as untrusted data like every other source.
 */
public interface AdditionalContextProvider {

	/**
	 * @return additional sources, never {@code null}; an empty list when nothing is relevant
	 */
	List<ContextSource> retrieve(AnalysisRequest request);

}
