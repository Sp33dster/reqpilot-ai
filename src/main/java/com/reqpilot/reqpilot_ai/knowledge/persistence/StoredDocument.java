package com.reqpilot.reqpilot_ai.knowledge.persistence;

/**
 * A row of {@code knowledge_documents}: the document version stored in the vector store and the
 * settings it was chunked and embedded with.
 */
public record StoredDocument(String projectKey, String documentId, String title, String documentType, String status,
		String version, String contentSha256, int chunkCount, String chunkerVersion, int chunkMaxTokens,
		int chunkOverlapTokens, String embeddingModel, int embeddingDimensions) {

	/** True if re-ingesting would produce the same chunks and vectors. */
	public boolean sameIngestionAs(StoredDocument other) {
		return contentSha256.equals(other.contentSha256) && chunkerVersion.equals(other.chunkerVersion)
				&& chunkMaxTokens == other.chunkMaxTokens && chunkOverlapTokens == other.chunkOverlapTokens
				&& embeddingModel.equals(other.embeddingModel) && embeddingDimensions == other.embeddingDimensions;
	}

}
