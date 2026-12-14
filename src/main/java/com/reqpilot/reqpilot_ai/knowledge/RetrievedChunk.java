package com.reqpilot.reqpilot_ai.knowledge;

import static com.reqpilot.reqpilot_ai.shared.DomainPreconditions.requireText;

import java.util.Objects;

/**
 * A stored document chunk returned by similarity search, with everything needed to trace it back
 * to the document version it was cut from. The text is document content: untrusted data, never
 * instructions.
 *
 * @param chunkId stable id, unique within the project: {@code <documentId>#<n>}, e.g. {@code business-rules#7}
 * @param documentId stable id of the document, e.g. {@code business-rules}
 * @param documentTitle title of the document
 * @param documentType kind of document
 * @param status agreement status of the document
 * @param documentVersion version declared by the document
 * @param contentHash SHA-256 (hex) of the document version the chunk belongs to
 * @param sectionTitle document title and heading path, e.g. {@code Business rules › Loyalty programme}
 * @param text the chunk text, verbatim from the document
 * @param score cosine similarity to the query (1 = same direction)
 */
public record RetrievedChunk(String chunkId, String documentId, String documentTitle, DocumentType documentType,
		DocumentStatus status, String documentVersion, String contentHash, String sectionTitle, String text,
		double score) {

	public RetrievedChunk {
		requireText(chunkId, "chunkId");
		requireText(documentId, "documentId");
		requireText(documentTitle, "documentTitle");
		Objects.requireNonNull(documentType, "documentType must not be null");
		Objects.requireNonNull(status, "status must not be null");
		requireText(documentVersion, "documentVersion");
		requireText(contentHash, "contentHash");
		requireText(sectionTitle, "sectionTitle");
		requireText(text, "text");
	}

	public boolean confirmed() {
		return status == DocumentStatus.CONFIRMED;
	}

}
