package com.reqpilot.reqpilot_ai.knowledge.persistence;

import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Access to {@code knowledge_documents}: one row per stored document version and project. */
@Repository
public class KnowledgeDocumentRepository {

	private final JdbcClient jdbc;

	public KnowledgeDocumentRepository(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<StoredDocument> find(String projectKey, String documentId) {
		return jdbc.sql("""
				SELECT project_key, document_id, title, document_type, status, version, content_sha256, chunk_count,
				       chunker_version, chunk_max_tokens, chunk_overlap_tokens, embedding_model, embedding_dimensions
				FROM knowledge_documents
				WHERE project_key = :projectKey AND document_id = :documentId""")
			.param("projectKey", projectKey)
			.param("documentId", documentId)
			.query(StoredDocument.class)
			.optional();
	}

	/**
	 * Number of stored documents of a project, in total and embedded by the given model (one
	 * statement). Lets retrieval skip the embedding call when there is nothing comparable to search.
	 */
	public DocumentCounts countDocuments(String projectKey, String embeddingModel) {
		return jdbc.sql("""
				SELECT count(*) AS total, count(*) FILTER (WHERE embedding_model = :embeddingModel) AS with_model
				FROM knowledge_documents
				WHERE project_key = :projectKey""")
			.param("projectKey", projectKey)
			.param("embeddingModel", embeddingModel)
			.query(DocumentCounts.class)
			.single();
	}

	/** Inserts the document or replaces the stored version (one statement). */
	public void save(StoredDocument document) {
		jdbc.sql("""
				INSERT INTO knowledge_documents (project_key, document_id, title, document_type, status, version,
				       content_sha256, chunk_count, chunker_version, chunk_max_tokens, chunk_overlap_tokens,
				       embedding_model, embedding_dimensions)
				VALUES (:projectKey, :documentId, :title, :documentType, :status, :version, :contentSha256,
				        :chunkCount, :chunkerVersion, :chunkMaxTokens, :chunkOverlapTokens, :embeddingModel,
				        :embeddingDimensions)
				ON CONFLICT (project_key, document_id) DO UPDATE SET
				       title = EXCLUDED.title, document_type = EXCLUDED.document_type, status = EXCLUDED.status,
				       version = EXCLUDED.version, content_sha256 = EXCLUDED.content_sha256,
				       chunk_count = EXCLUDED.chunk_count, chunker_version = EXCLUDED.chunker_version,
				       chunk_max_tokens = EXCLUDED.chunk_max_tokens, chunk_overlap_tokens = EXCLUDED.chunk_overlap_tokens,
				       embedding_model = EXCLUDED.embedding_model, embedding_dimensions = EXCLUDED.embedding_dimensions,
				       ingested_at = now()""")
			.paramSource(document)
			.update();
	}

}
