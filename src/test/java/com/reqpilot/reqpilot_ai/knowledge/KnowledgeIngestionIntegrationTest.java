package com.reqpilot.reqpilot_ai.knowledge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verifyNoInteractions;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.knowledge.IngestionReport.DocumentResult;
import com.reqpilot.reqpilot_ai.knowledge.IngestionReport.Outcome;
import com.reqpilot.reqpilot_ai.knowledge.demo.DemoKnowledgeBase;
import com.reqpilot.reqpilot_ai.knowledge.internal.KnowledgeVectorStore;
import com.reqpilot.reqpilot_ai.knowledge.internal.MarkdownChunker;
import com.reqpilot.reqpilot_ai.knowledge.persistence.KnowledgeDocumentRepository;
import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ingestion into the real pgvector table (Testcontainers) with deterministic embeddings.
 * Deliberately not {@code @Transactional}: ingestion manages its own transactions.
 */
@KnowledgeIntegrationTest
class KnowledgeIngestionIntegrationTest {

	private static final String PROJECT = DemoKnowledgeBase.PROJECT_KEY;

	private static final String DOCUMENT = """
			---
			title: Shipping rules
			type: BUSINESS_RULES
			status: DRAFT
			version: 1
			---
			# Shipping rules

			## Carriers

			Parcels are shipped with the contracted carrier.

			## Delivery times

			Delivery times are shown at checkout.

			## Tracking

			Customers receive a tracking link by email.
			""";

	@Autowired
	private KnowledgeIngestionService ingestion;

	@Autowired
	private DeterministicEmbeddingGateway embeddings;

	@Autowired
	private EmbeddingModel springAiEmbeddingModel;

	@Autowired
	private KnowledgeVectorStore vectorStore;

	@Autowired
	private KnowledgeDocumentRepository repository;

	@Autowired
	private TransactionTemplate transactionTemplate;

	@Autowired
	private JdbcClient jdbc;

	@BeforeEach
	void cleanKnowledgeBase() {
		jdbc.sql("DELETE FROM vector_store").update();
		jdbc.sql("DELETE FROM knowledge_documents").update();
		embeddings.reset();
	}

	@Test
	void storesChunksWithEmbeddingsAndMetadataInPgvector() {
		MarkdownDocument shipping = MarkdownDocument.parse("shipping-rules", DOCUMENT);

		IngestionReport report = ingestion.ingest(PROJECT, List.of(shipping));

		assertThat(report.documents()).containsExactly(
				new DocumentResult("shipping-rules", Outcome.CREATED, 3, shipping.contentHash()));
		assertThat(jdbc.sql("SELECT count(*) FROM vector_store").query(Integer.class).single()).isEqualTo(3);
		assertThat(jdbc.sql("SELECT DISTINCT vector_dims(embedding) FROM vector_store").query(Integer.class).list())
			.containsExactly(1536);

		Map<String, Object> row = jdbc.sql("""
				SELECT id::text AS id, content, metadata::text AS metadata FROM vector_store
				WHERE metadata->>'chunkId' = 'shipping-rules#2'""").query().singleRow();
		assertThat(row.get("id")).as("stable row id derived from project and chunk id")
			.isEqualTo(UUID.nameUUIDFromBytes("ECOMMERCE/shipping-rules#2".getBytes(StandardCharsets.UTF_8)).toString());
		assertThat(row.get("content")).isEqualTo("Delivery times are shown at checkout.");
		assertThat(JsonMapper.builder().build().readValue((String) row.get("metadata"), Map.class))
			.containsAllEntriesOf(Map.of("projectKey", PROJECT, "documentId", "shipping-rules", "documentTitle",
					"Shipping rules", "documentType", "BUSINESS_RULES", "documentStatus", "DRAFT", "documentVersion", "1",
					"contentHash", shipping.contentHash(), "chunkId", "shipping-rules#2", "chunkIndex", 2,
					"sectionTitle", "Shipping rules › Delivery times"))
			.containsEntry("embeddingModel", DeterministicEmbeddingGateway.MODEL_ID);

		assertThat(repository.find(PROJECT, "shipping-rules")).hasValueSatisfying(stored -> {
			assertThat(stored.contentSha256()).isEqualTo(shipping.contentHash());
			assertThat(stored.version()).isEqualTo("1");
			assertThat(stored.status()).isEqualTo("DRAFT");
			assertThat(stored.chunkCount()).isEqualTo(3);
			assertThat(stored.chunkerVersion()).isEqualTo(MarkdownChunker.VERSION);
			assertThat(stored.chunkMaxTokens()).isEqualTo(400);
			assertThat(stored.chunkOverlapTokens()).isEqualTo(50);
			assertThat(stored.embeddingModel()).isEqualTo(DeterministicEmbeddingGateway.MODEL_ID);
			assertThat(stored.embeddingDimensions()).isEqualTo(1536);
		});
	}

	@Test
	void repeatedIngestionSkipsUnchangedDocumentsWithoutEmbeddingOrDuplicates() {
		List<MarkdownDocument> documents = DemoKnowledgeBase.documents();
		IngestionReport first = ingestion.ingest(PROJECT, documents);
		int embeddedTexts = embeddings.embeddedTexts();
		List<String> rowsBefore = rowIds();
		Object ingestedAt = jdbc.sql("SELECT max(ingested_at) FROM knowledge_documents").query().singleValue();

		IngestionReport second = ingestion.ingest(PROJECT, documents);

		assertThat(first.count(Outcome.CREATED)).isEqualTo(4);
		assertThat(second.count(Outcome.UNCHANGED)).isEqualTo(4);
		assertThat(second.documents()).extracting(DocumentResult::chunks)
			.isEqualTo(first.documents().stream().map(DocumentResult::chunks).toList());
		assertThat(embeddings.embeddedTexts()).as("no embedding call for unchanged documents").isEqualTo(embeddedTexts);
		assertThat(rowIds()).isEqualTo(rowsBefore).doesNotHaveDuplicates();
		assertThat(rowsBefore).hasSize(first.documents().stream().mapToInt(DocumentResult::chunks).sum());
		assertThat(jdbc.sql("SELECT max(ingested_at) FROM knowledge_documents").query().singleValue())
			.isEqualTo(ingestedAt);
	}

	@Test
	void changedDocumentReplacesAllItsChunksAndLeavesOthersAlone() {
		ingestion.ingest(PROJECT, List.of(MarkdownDocument.parse("shipping-rules", DOCUMENT)));
		ingestion.ingest("OTHERSHOP", List.of(MarkdownDocument.parse("shipping-rules", DOCUMENT)));
		MarkdownDocument shorter = MarkdownDocument.parse("shipping-rules",
				DOCUMENT.substring(0, DOCUMENT.indexOf("## Delivery times")).replace("version: 1", "version: 2"));

		IngestionReport report = ingestion.ingest(PROJECT, List.of(shorter));

		assertThat(report.documents()).singleElement()
			.satisfies(result -> assertThat(result.outcome()).isEqualTo(Outcome.UPDATED))
			.satisfies(result -> assertThat(result.chunks()).isEqualTo(1));
		assertThat(chunkIds(PROJECT)).containsExactly("shipping-rules#1");
		assertThat(jdbc.sql("SELECT DISTINCT metadata->>'documentVersion' FROM vector_store "
				+ "WHERE metadata->>'projectKey' = 'ECOMMERCE'").query(String.class).list()).containsExactly("2");
		assertThat(chunkIds("OTHERSHOP")).as("same document id in another project is untouched")
			.containsExactly("shipping-rules#1", "shipping-rules#2", "shipping-rules#3");
		assertThat(repository.find(PROJECT, "shipping-rules")).hasValueSatisfying(
				stored -> assertThat(stored.contentSha256()).isEqualTo(shorter.contentHash()));
	}

	@Test
	void statusChangeIsANewVersion() {
		ingestion.ingest(PROJECT, List.of(MarkdownDocument.parse("shipping-rules", DOCUMENT)));

		IngestionReport report = ingestion
			.ingest(PROJECT, List.of(MarkdownDocument.parse("shipping-rules", DOCUMENT.replace("DRAFT", "CONFIRMED"))));

		assertThat(report.documents().getFirst().outcome()).isEqualTo(Outcome.UPDATED);
		assertThat(jdbc.sql("SELECT DISTINCT metadata->>'documentStatus' FROM vector_store").query(String.class).list())
			.containsExactly("CONFIRMED");
	}

	@Test
	void embedsWithoutAnOpenTransactionAndNeverThroughSpringAiEmbeddingModel() {
		ingestion.ingest(PROJECT, DemoKnowledgeBase.documents());

		assertThat(embeddings.embeddedTexts()).isPositive();
		assertThat(embeddings.calledInTransaction()).isFalse();
		verifyNoInteractions(springAiEmbeddingModel);
	}

	@Test
	void rejectsVectorsOfTheWrongSizeBeforeWritingAnything() {
		EmbeddingGateway wrongSize = new EmbeddingGateway() {

			@Override
			public float[] embed(String text) {
				return new float[] { 1f, 0f, 0f };
			}

			@Override
			public List<float[]> embedAll(List<String> texts) {
				return texts.stream().map(this::embed).toList();
			}

			@Override
			public String modelId() {
				return "three-dimensional";
			}
		};
		var service = new KnowledgeIngestionService(new MarkdownChunker(new JTokkitTokenCountEstimator(), 400, 50),
				wrongSize, vectorStore, repository, transactionTemplate, 1536);

		assertThatThrownBy(() -> service.ingest(PROJECT, List.of(MarkdownDocument.parse("shipping-rules", DOCUMENT))))
			.isInstanceOf(IllegalStateException.class)
			.hasMessage("Embedding model three-dimensional returned 3 dimensions, the vector store expects 1536 "
					+ "(spring.ai.vectorstore.pgvector.dimensions and vector_store.embedding)");
		assertThat(jdbc.sql("SELECT count(*) FROM vector_store").query(Integer.class).single()).isZero();
		assertThat(repository.find(PROJECT, "shipping-rules")).isEmpty();
	}

	@Test
	void rejectsMalformedProjectKeysAndRepeatedDocumentIds() {
		MarkdownDocument shipping = MarkdownDocument.parse("shipping-rules", DOCUMENT);

		assertThatThrownBy(() -> ingestion.ingest("ecommerce", List.of(shipping)))
			.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> ingestion.ingest(PROJECT, List.of(shipping, shipping)))
			.isInstanceOf(IllegalArgumentException.class)
			.hasMessage("Duplicate knowledge document id shipping-rules");
		assertThat(embeddings.embeddedTexts()).isZero();
	}

	private List<String> rowIds() {
		return jdbc.sql("SELECT id::text FROM vector_store ORDER BY id").query(String.class).list();
	}

	private List<String> chunkIds(String projectKey) {
		return jdbc.sql("""
				SELECT metadata->>'chunkId' FROM vector_store WHERE metadata->>'projectKey' = ?
				ORDER BY (metadata->>'chunkIndex')::int""").param(projectKey).query(String.class).list();
	}

}
