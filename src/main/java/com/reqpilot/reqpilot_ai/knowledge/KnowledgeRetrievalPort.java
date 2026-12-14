package com.reqpilot.reqpilot_ai.knowledge;

import java.util.List;

/**
 * Public retrieval API of the knowledge module: semantic search over the ingested documents of one
 * project. Implementations call a remote embedding model: never invoke them inside a database
 * transaction.
 */
public interface KnowledgeRetrievalPort {

	/**
	 * @return the most similar chunks of the query's project, most similar first, at most the
	 * configured top-k; empty when nothing is stored or retrieval is disabled
	 * @throws com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException if the query embedding fails
	 */
	List<RetrievedChunk> retrieve(KnowledgeQuery query);

}
