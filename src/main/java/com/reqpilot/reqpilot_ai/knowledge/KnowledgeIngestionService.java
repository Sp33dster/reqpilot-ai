package com.reqpilot.reqpilot_ai.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import com.reqpilot.reqpilot_ai.knowledge.IngestionReport.DocumentResult;
import com.reqpilot.reqpilot_ai.knowledge.IngestionReport.Outcome;
import com.reqpilot.reqpilot_ai.knowledge.internal.DocumentChunk;
import com.reqpilot.reqpilot_ai.knowledge.internal.KnowledgeVectorStore;
import com.reqpilot.reqpilot_ai.knowledge.internal.MarkdownChunker;
import com.reqpilot.reqpilot_ai.knowledge.persistence.KnowledgeDocumentRepository;
import com.reqpilot.reqpilot_ai.knowledge.persistence.StoredDocument;
import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.transaction.support.TransactionTemplate;

/**
 * Public ingestion API of the knowledge module: chunks Markdown documents, embeds the chunks and
 * stores them with their metadata in pgvector.
 *
 * <p>Per document:
 * <ol>
 * <li>Unchanged documents (same content hash, chunker, chunk sizes, embedding model and vector size
 * as stored in {@code knowledge_documents}) are skipped: no embedding call, no write.</li>
 * <li>Otherwise the document is chunked and embedded <em>without</em> an open transaction, and every
 * vector is checked against the configured vector size.</li>
 * <li>One transaction then deletes the document's old chunks, writes the new ones and records the
 * version. Readers see either the old or the new version, never a mix or duplicates.</li>
 * </ol>
 * Documents of other projects are never touched. Documents missing from the input are kept.
 */
public class KnowledgeIngestionService {

	private static final Logger log = LoggerFactory.getLogger(KnowledgeIngestionService.class);

	private static final Pattern PROJECT_KEY = Pattern.compile("[A-Z][A-Z0-9_]{1,31}");

	private final MarkdownChunker chunker;

	private final EmbeddingGateway embeddingGateway;

	private final KnowledgeVectorStore vectorStore;

	private final KnowledgeDocumentRepository repository;

	private final TransactionTemplate transaction;

	private final int dimensions;

	public KnowledgeIngestionService(MarkdownChunker chunker, EmbeddingGateway embeddingGateway,
			KnowledgeVectorStore vectorStore, KnowledgeDocumentRepository repository, TransactionTemplate transaction,
			int dimensions) {
		this.chunker = chunker;
		this.embeddingGateway = embeddingGateway;
		this.vectorStore = vectorStore;
		this.repository = repository;
		this.transaction = transaction;
		this.dimensions = dimensions;
	}

	/**
	 * Not transactional on purpose: embedding calls run without an open transaction. Documents are
	 * processed in order; a failure stops the run, earlier documents stay ingested.
	 * @throws IllegalArgumentException if the project key is malformed or a document id is repeated
	 * @throws IllegalStateException if the embedding model returns vectors of the wrong size
	 * @throws com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException if an embedding call fails
	 */
	public IngestionReport ingest(String projectKey, List<MarkdownDocument> documents) {
		if (projectKey == null || !PROJECT_KEY.matcher(projectKey).matches()) {
			throw new IllegalArgumentException("projectKey must match " + PROJECT_KEY.pattern());
		}
		Set<String> ids = new HashSet<>();
		for (MarkdownDocument document : documents) {
			if (!ids.add(document.documentId())) {
				throw new IllegalArgumentException("Duplicate knowledge document id " + document.documentId());
			}
		}
		List<DocumentResult> results = new ArrayList<>();
		for (MarkdownDocument document : documents) {
			results.add(ingest(projectKey, document));
		}
		IngestionReport report = new IngestionReport(projectKey, results);
		log.info("Knowledge ingestion for project {}: {} documents ({} created, {} updated, {} unchanged)", projectKey,
				results.size(), report.count(Outcome.CREATED), report.count(Outcome.UPDATED),
				report.count(Outcome.UNCHANGED));
		return report;
	}

	private DocumentResult ingest(String projectKey, MarkdownDocument document) {
		String embeddingModel = embeddingGateway.modelId();
		StoredDocument candidate = new StoredDocument(projectKey, document.documentId(), document.title(),
				document.type().name(), document.status().name(), document.version(), document.contentHash(), 0,
				MarkdownChunker.VERSION, chunker.maxTokens(), chunker.overlapTokens(), embeddingModel, dimensions);
		Optional<StoredDocument> stored = repository.find(projectKey, document.documentId());
		if (stored.isPresent() && stored.get().sameIngestionAs(candidate)) {
			log.info("Knowledge document {}/{} unchanged (version {}): skipped", projectKey, document.documentId(),
					document.version());
			return new DocumentResult(document.documentId(), Outcome.UNCHANGED, stored.get().chunkCount(),
					candidate.contentSha256());
		}

		List<DocumentChunk> chunks = chunker.chunk(document);
		long started = System.nanoTime();
		List<float[]> vectors = chunks.isEmpty() ? List.of()
				: embeddingGateway.embedAll(chunks.stream().map(DocumentChunk::embeddingInput).toList());
		long embeddingMs = (System.nanoTime() - started) / 1_000_000;
		requireDimensions(vectors, embeddingModel);

		StoredDocument ingested = new StoredDocument(projectKey, document.documentId(), document.title(),
				document.type().name(), document.status().name(), document.version(), candidate.contentSha256(),
				chunks.size(), MarkdownChunker.VERSION, chunker.maxTokens(), chunker.overlapTokens(), embeddingModel,
				dimensions);
		transaction.executeWithoutResult(status -> {
			vectorStore.replace(projectKey, document, chunks, vectors, embeddingModel);
			repository.save(ingested);
		});
		Outcome outcome = stored.isPresent() ? Outcome.UPDATED : Outcome.CREATED;
		log.info("Knowledge document {}/{} {} (version {}): {} chunks, max {} tokens, embedded by {} in {} ms",
				projectKey, document.documentId(), outcome, document.version(), chunks.size(),
				chunks.stream().mapToInt(DocumentChunk::tokenCount).max().orElse(0), embeddingModel, embeddingMs);
		return new DocumentResult(document.documentId(), outcome, chunks.size(), candidate.contentSha256());
	}

	private void requireDimensions(List<float[]> vectors, String embeddingModel) {
		for (float[] vector : vectors) {
			if (vector.length != dimensions) {
				throw new IllegalStateException("Embedding model " + embeddingModel + " returned " + vector.length
						+ " dimensions, the vector store expects " + dimensions
						+ " (spring.ai.vectorstore.pgvector.dimensions and vector_store.embedding)");
			}
		}
	}

}
