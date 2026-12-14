package com.reqpilot.reqpilot_ai.knowledge;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.List;

import com.reqpilot.reqpilot_ai.knowledge.demo.DemoKnowledgeBase;
import com.reqpilot.reqpilot_ai.knowledge.internal.DocumentChunk;
import com.reqpilot.reqpilot_ai.knowledge.internal.KnowledgeVectorStore;
import com.reqpilot.reqpilot_ai.knowledge.internal.MarkdownChunker;
import com.reqpilot.reqpilot_ai.knowledge.internal.PgVectorKnowledgeRetrieval;
import com.reqpilot.reqpilot_ai.knowledge.persistence.KnowledgeDocumentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Similarity search over the demo knowledge base in pgvector, with deterministic bag-of-words
 * embeddings: rankings follow word overlap, so the expected results are stable.
 */
@KnowledgeIntegrationTest
class KnowledgeRetrievalIntegrationTest {

	private static final String LOYALTY_BRIEF = "Customers should be able to collect loyalty points for purchases "
			+ "and exchange them for discounts.";

	/** Same document id as in ECOMMERCE, with loyalty rules that must never leak into ECOMMERCE results. */
	private static final String OTHER_PROJECT_RULES = """
			---
			title: Business rules
			type: BUSINESS_RULES
			status: CONFIRMED
			version: 9
			---
			# Business rules

			## Loyalty programme

			OTHERSHOP_MARKER loyalty members collect points for purchases and exchange points for discounts.
			""";

	@Autowired
	private KnowledgeIngestionService ingestion;

	@Autowired
	private KnowledgeRetrievalPort retrieval;

	@Autowired
	private KnowledgeVectorStore vectorStore;

	@Autowired
	private DeterministicEmbeddingGateway embeddings;

	@Autowired
	private KnowledgeDocumentRepository documents;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	void ingestTwoProjects() {
		jdbc.sql("DELETE FROM vector_store").update();
		jdbc.sql("DELETE FROM knowledge_documents").update();
		ingestion.ingest(DemoKnowledgeBase.PROJECT_KEY, DemoKnowledgeBase.documents());
		ingestion.ingest("OTHERSHOP", List.of(MarkdownDocument.parse("business-rules", OTHER_PROJECT_RULES)));
	}

	@Test
	void findsTheLoyaltyRulesForTheLoyaltyScenario() {
		List<RetrievedChunk> chunks = retrieval.retrieve(new KnowledgeQuery("ECOMMERCE", LOYALTY_BRIEF));

		assertThat(chunks).hasSize(5);
		assertThat(chunks.getFirst().sectionTitle()).isEqualTo("Business rules › Loyalty programme");
		assertThat(chunks.getFirst().text()).contains("the earning rate has not been decided yet");
		assertThat(chunks).isSortedAccordingTo(Comparator.comparingDouble(RetrievedChunk::score).reversed());
		assertThat(chunks).allSatisfy(chunk -> assertThat(chunk.score()).isBetween(0.0, 1.0));
	}

	@Test
	void topKIsTheConfiguredFive() {
		assertThat(retrieval.retrieve(new KnowledgeQuery("ECOMMERCE", "the order"))).hasSize(5);
	}

	@Test
	void neverReturnsChunksOfAnotherProject() {
		List<RetrievedChunk> ecommerce = retrieval.retrieve(new KnowledgeQuery("ECOMMERCE", "OTHERSHOP_MARKER " + LOYALTY_BRIEF));
		List<RetrievedChunk> other = retrieval.retrieve(new KnowledgeQuery("OTHERSHOP", LOYALTY_BRIEF));

		assertThat(ecommerce).isNotEmpty().allSatisfy(chunk -> {
			assertThat(chunk.text()).doesNotContain("OTHERSHOP_MARKER");
			assertThat(chunk.documentVersion()).isNotEqualTo("9");
		});
		assertThat(other).singleElement().satisfies(chunk -> {
			assertThat(chunk.chunkId()).isEqualTo("business-rules#1");
			assertThat(chunk.text()).contains("OTHERSHOP_MARKER");
		});
	}

	@Test
	void projectWithoutDocumentsNeedsNoEmbeddingCall() {
		embeddings.reset();

		assertThat(retrieval.retrieve(new KnowledgeQuery("UNKNOWN", LOYALTY_BRIEF))).isEmpty();
		assertThat(embeddings.embeddedTexts()).isZero();
	}

	@Test
	void neverComparesVectorsOfAnotherEmbeddingModel() {
		jdbc.sql("UPDATE knowledge_documents SET embedding_model = 'old-model' WHERE project_key = 'OTHERSHOP'").update();
		jdbc.sql("""
				UPDATE vector_store SET metadata = jsonb_set(metadata::jsonb, '{embeddingModel}', '"old-model"')::json
				WHERE metadata->>'projectKey' = 'OTHERSHOP'""").update();
		embeddings.reset();

		assertThat(retrieval.retrieve(new KnowledgeQuery("OTHERSHOP", LOYALTY_BRIEF))).isEmpty();
		assertThat(embeddings.embeddedTexts()).isZero();

		// Stale chunks are also excluded by the search itself, e.g. after a partial re-ingestion.
		jdbc.sql("UPDATE knowledge_documents SET embedding_model = :model WHERE project_key = 'OTHERSHOP'")
			.param("model", DeterministicEmbeddingGateway.MODEL_ID)
			.update();
		assertThat(retrieval.retrieve(new KnowledgeQuery("OTHERSHOP", LOYALTY_BRIEF))).isEmpty();
	}

	@Test
	void filtersByDocumentType() {
		var qualityOnly = new PgVectorKnowledgeRetrieval(embeddings, vectorStore, documents, 3,
				List.of(DocumentType.QUALITY_STANDARD), 1536);

		List<RetrievedChunk> chunks = qualityOnly.retrieve(new KnowledgeQuery("ECOMMERCE", LOYALTY_BRIEF));

		assertThat(chunks).hasSize(3).allSatisfy(chunk -> {
			assertThat(chunk.documentType()).isEqualTo(DocumentType.QUALITY_STANDARD);
			assertThat(chunk.documentId()).isEqualTo("qa-standards");
		});
	}

	@Test
	void preservesTheSourceMetadataOfEveryChunk() {
		MarkdownDocument rules = DemoKnowledgeBase.documents()
			.stream()
			.filter(document -> document.documentId().equals("business-rules"))
			.findFirst()
			.orElseThrow();
		List<DocumentChunk> expected = new MarkdownChunker(new JTokkitTokenCountEstimator(), 400, 50).chunk(rules);

		RetrievedChunk loyalty = retrieval.retrieve(new KnowledgeQuery("ECOMMERCE", LOYALTY_BRIEF)).getFirst();

		DocumentChunk source = expected.stream()
			.filter(chunk -> chunk.chunkId().equals(loyalty.chunkId()))
			.findFirst()
			.orElseThrow();
		assertThat(loyalty.documentId()).isEqualTo("business-rules");
		assertThat(loyalty.documentTitle()).isEqualTo("Business rules");
		assertThat(loyalty.documentType()).isEqualTo(DocumentType.BUSINESS_RULES);
		assertThat(loyalty.status()).isEqualTo(DocumentStatus.CONFIRMED);
		assertThat(loyalty.confirmed()).isTrue();
		assertThat(loyalty.documentVersion()).isEqualTo("2.3");
		assertThat(loyalty.contentHash()).isEqualTo(rules.contentHash());
		assertThat(loyalty.sectionTitle()).isEqualTo(source.sectionTitle());
		assertThat(loyalty.text()).isEqualTo(source.text());
		assertThat(rules.body()).contains(loyalty.text());
	}

}
