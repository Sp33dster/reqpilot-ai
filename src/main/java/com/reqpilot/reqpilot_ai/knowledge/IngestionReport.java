package com.reqpilot.reqpilot_ai.knowledge;

import java.util.List;

/**
 * Result of one ingestion run.
 *
 * @param projectKey project the documents were ingested for
 * @param documents one entry per document, in input order
 */
public record IngestionReport(String projectKey, List<DocumentResult> documents) {

	public IngestionReport {
		documents = List.copyOf(documents);
	}

	public long count(Outcome outcome) {
		return documents.stream().filter(document -> document.outcome() == outcome).count();
	}

	/**
	 * @param documentId the document
	 * @param outcome what happened
	 * @param chunks chunks stored for the document after the run
	 * @param contentHash SHA-256 of the stored document version
	 */
	public record DocumentResult(String documentId, Outcome outcome, int chunks, String contentHash) {
	}

	public enum Outcome {

		/** First ingestion of the document in this project. */
		CREATED,

		/** Content, metadata or ingestion settings changed: chunks were replaced. */
		UPDATED,

		/** Same version and settings as stored: nothing was embedded or written. */
		UNCHANGED

	}

}
