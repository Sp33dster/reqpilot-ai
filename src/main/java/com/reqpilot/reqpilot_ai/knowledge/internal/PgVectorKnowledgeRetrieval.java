package com.reqpilot.reqpilot_ai.knowledge.internal;

import java.util.List;
import java.util.Locale;

import com.reqpilot.reqpilot_ai.knowledge.DocumentType;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeQuery;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeRetrievalPort;
import com.reqpilot.reqpilot_ai.knowledge.RetrievedChunk;
import com.reqpilot.reqpilot_ai.knowledge.persistence.DocumentCounts;
import com.reqpilot.reqpilot_ai.knowledge.persistence.KnowledgeDocumentRepository;
import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Retrieval over pgvector: the query text is embedded through {@link EmbeddingGateway} (no open
 * transaction), then the configured top-k chunks of the query's project are found by exact cosine
 * search, optionally restricted to some document types. Only chunks embedded by the current model
 * are searched. Without such chunks the project has nothing to retrieve: no embedding call is made,
 * so analyses of projects without a knowledge base do not depend on the embedding model. Logs ids,
 * scores and durations only.
 */
public class PgVectorKnowledgeRetrieval implements KnowledgeRetrievalPort {

	private static final Logger log = LoggerFactory.getLogger(PgVectorKnowledgeRetrieval.class);

	private final EmbeddingGateway embeddingGateway;

	private final KnowledgeVectorStore vectorStore;

	private final KnowledgeDocumentRepository documents;

	private final int topK;

	private final List<DocumentType> documentTypes;

	private final int dimensions;

	public PgVectorKnowledgeRetrieval(EmbeddingGateway embeddingGateway, KnowledgeVectorStore vectorStore,
			KnowledgeDocumentRepository documents, int topK, List<DocumentType> documentTypes, int dimensions) {
		if (topK < 1) {
			throw new IllegalArgumentException("topK must be positive");
		}
		this.embeddingGateway = embeddingGateway;
		this.vectorStore = vectorStore;
		this.documents = documents;
		this.topK = topK;
		this.documentTypes = List.copyOf(documentTypes);
		this.dimensions = dimensions;
	}

	@Override
	public List<RetrievedChunk> retrieve(KnowledgeQuery query) {
		String model = embeddingGateway.modelId();
		DocumentCounts stored = documents.countDocuments(query.projectKey(), model);
		if (stored.withModel() == 0) {
			if (stored.total() > 0) {
				log.warn("Knowledge retrieval for project {} skipped: its {} documents were embedded by another model "
						+ "than {}; ingest them again", query.projectKey(), stored.total(), model);
			}
			else {
				log.debug("Knowledge retrieval for project {} skipped: no documents ingested", query.projectKey());
			}
			return List.of();
		}
		long started = System.nanoTime();
		float[] vector = embeddingGateway.embed(query.text());
		if (vector.length != dimensions) {
			throw new IllegalStateException("Embedding model " + model + " returned "
					+ vector.length + " dimensions, the vector store expects " + dimensions);
		}
		List<RetrievedChunk> chunks = vectorStore.search(query.projectKey(), model, vector, topK, documentTypes);
		log.info("Knowledge retrieval for project {}: {} of top-{} chunks in {} ms: {}", query.projectKey(),
				chunks.size(), topK, (System.nanoTime() - started) / 1_000_000,
				chunks.stream().map(chunk -> chunk.chunkId() + String.format(Locale.ROOT, " (%.3f)", chunk.score())).toList());
		return chunks;
	}

}
