package com.reqpilot.reqpilot_ai.knowledge.internal;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.knowledge.DocumentStatus;
import com.reqpilot.reqpilot_ai.knowledge.DocumentType;
import com.reqpilot.reqpilot_ai.knowledge.MarkdownDocument;
import com.reqpilot.reqpilot_ai.knowledge.RetrievedChunk;

import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.EmbeddedDocument;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.filter.Filter;
import org.springframework.ai.vectorstore.filter.FilterExpressionBuilder;

/**
 * The knowledge module's view of Spring AI's {@link VectorStore} (table {@code vector_store}, owned
 * by Flyway). Vectors are always supplied by the caller ({@link VectorStore#upsert},
 * {@link VectorStore#similaritySearch(float[], SearchRequest)}): the store never calls an embedding
 * model, so every embedding goes through {@code shared.llm.EmbeddingGateway}.
 *
 * <p>Row id: a name-based UUID of project key and chunk id, so the same chunk always maps to the same
 * row. Metadata keys are the constants below; retrieval filters on {@link #PROJECT_KEY} and
 * {@link #DOCUMENT_TYPE}.
 */
public class KnowledgeVectorStore {

	static final String PROJECT_KEY = "projectKey";

	static final String DOCUMENT_ID = "documentId";

	static final String DOCUMENT_TITLE = "documentTitle";

	static final String DOCUMENT_TYPE = "documentType";

	static final String DOCUMENT_STATUS = "documentStatus";

	static final String DOCUMENT_VERSION = "documentVersion";

	static final String CONTENT_HASH = "contentHash";

	static final String CHUNK_ID = "chunkId";

	static final String CHUNK_INDEX = "chunkIndex";

	static final String SECTION_TITLE = "sectionTitle";

	static final String EMBEDDING_MODEL = "embeddingModel";

	private final VectorStore vectorStore;

	public KnowledgeVectorStore(VectorStore vectorStore) {
		this.vectorStore = vectorStore;
	}

	/** Deletes every stored chunk of the document, then writes the new ones. Call inside one transaction. */
	public void replace(String projectKey, MarkdownDocument document, List<DocumentChunk> chunks, List<float[]> vectors,
			String embeddingModel) {
		if (chunks.size() != vectors.size()) {
			throw new IllegalArgumentException(chunks.size() + " chunks but " + vectors.size() + " vectors");
		}
		FilterExpressionBuilder filter = new FilterExpressionBuilder();
		vectorStore.delete(filter
			.and(filter.eq(PROJECT_KEY, projectKey), filter.eq(DOCUMENT_ID, document.documentId()))
			.build());
		String contentHash = document.contentHash();
		List<EmbeddedDocument> entries = new ArrayList<>(chunks.size());
		for (int i = 0; i < chunks.size(); i++) {
			DocumentChunk chunk = chunks.get(i);
			Map<String, Object> metadata = new LinkedHashMap<>();
			metadata.put(PROJECT_KEY, projectKey);
			metadata.put(DOCUMENT_ID, document.documentId());
			metadata.put(DOCUMENT_TITLE, document.title());
			metadata.put(DOCUMENT_TYPE, document.type().name());
			metadata.put(DOCUMENT_STATUS, document.status().name());
			metadata.put(DOCUMENT_VERSION, document.version());
			metadata.put(CONTENT_HASH, contentHash);
			metadata.put(CHUNK_ID, chunk.chunkId());
			metadata.put(CHUNK_INDEX, chunk.index());
			metadata.put(SECTION_TITLE, chunk.sectionTitle());
			metadata.put(EMBEDDING_MODEL, embeddingModel);
			Document row = Document.builder()
				.id(rowId(projectKey, chunk.chunkId()))
				.text(chunk.text())
				.metadata(metadata)
				.build();
			entries.add(new EmbeddedDocument(row, vectors.get(i)));
		}
		vectorStore.upsert(entries);
	}

	/**
	 * Exact cosine search (no approximate index, see V8) within one project, over chunks embedded by
	 * the same model as the query vector only: vectors of different models are not comparable.
	 */
	public List<RetrievedChunk> search(String projectKey, String embeddingModel, float[] queryVector, int topK,
			List<DocumentType> documentTypes) {
		FilterExpressionBuilder filter = new FilterExpressionBuilder();
		FilterExpressionBuilder.Op sameSpace = filter.and(filter.eq(PROJECT_KEY, projectKey),
				filter.eq(EMBEDDING_MODEL, embeddingModel));
		Filter.Expression expression = documentTypes.isEmpty() ? sameSpace.build()
				: filter.and(sameSpace,
						filter.in(DOCUMENT_TYPE, documentTypes.stream().map(type -> (Object) type.name()).toList()))
					.build();
		SearchRequest request = SearchRequest.builder()
			.topK(topK)
			.similarityThresholdAll()
			.filterExpression(expression)
			.build();
		return vectorStore.similaritySearch(queryVector, request).stream().map(KnowledgeVectorStore::chunk).toList();
	}

	static String rowId(String projectKey, String chunkId) {
		return UUID.nameUUIDFromBytes((projectKey + "/" + chunkId).getBytes(StandardCharsets.UTF_8)).toString();
	}

	private static RetrievedChunk chunk(Document row) {
		Map<String, Object> metadata = row.getMetadata();
		return new RetrievedChunk(text(metadata, CHUNK_ID), text(metadata, DOCUMENT_ID), text(metadata, DOCUMENT_TITLE),
				DocumentType.valueOf(text(metadata, DOCUMENT_TYPE)),
				DocumentStatus.valueOf(text(metadata, DOCUMENT_STATUS)), text(metadata, DOCUMENT_VERSION),
				text(metadata, CONTENT_HASH), text(metadata, SECTION_TITLE), row.getText(),
				row.getScore() == null ? 0.0 : row.getScore());
	}

	private static String text(Map<String, Object> metadata, String key) {
		Object value = metadata.get(key);
		if (value == null) {
			throw new IllegalStateException("Stored knowledge chunk has no metadata '" + key
					+ "': re-ingest the knowledge base");
		}
		return value.toString();
	}

}
