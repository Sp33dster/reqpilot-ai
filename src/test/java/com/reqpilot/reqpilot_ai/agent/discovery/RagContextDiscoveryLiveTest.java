package com.reqpilot.reqpilot_ai.agent.discovery;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.ContextSource;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.knowledge.IngestionReport;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeIngestionService;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeQuery;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeRetrievalPort;
import com.reqpilot.reqpilot_ai.knowledge.RetrievedChunk;
import com.reqpilot.reqpilot_ai.knowledge.demo.DemoKnowledgeBase;
import com.reqpilot.reqpilot_ai.requirement.demo.DemoDatasetLoader;
import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import com.reqpilot.reqpilot_ai.shared.provenance.SourceReference.SourceType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

/**
 * The RAG pipeline with real DIAL calls: ingests the demo knowledge base with real embeddings into a
 * Testcontainers database, checks the measured vector size, retrieves chunks for the loyalty
 * scenario and runs the Context Discovery Agent on SQL and RAG context. Disabled unless
 * {@code DIAL_LIVE_TESTS=true}; needs {@code DIAL_BASE_URL}, {@code DIAL_API_KEY} and Docker.
 * Asserts structure only and logs ids, scores and counts, never content.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = { "spring.ai.model.chat=openai", "spring.ai.model.embedding=openai",
		"spring.ai.vectorstore.type=pgvector", "reqpilot.knowledge.enabled=true" })
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "DIAL_LIVE_TESTS", matches = "true")
class RagContextDiscoveryLiveTest {

	private static final Logger log = LoggerFactory.getLogger(RagContextDiscoveryLiveTest.class);

	private static final AnalysisRequest REQUEST = new AnalysisRequest("ECOMMERCE", "LOYALTY",
			"Customers should be able to collect loyalty points for purchases and exchange them for discounts.");

	@Autowired
	private EmbeddingGateway embeddingGateway;

	@Autowired
	private KnowledgeIngestionService ingestion;

	@Autowired
	private KnowledgeRetrievalPort retrieval;

	@Autowired
	private ContextDiscoveryAgent agent;

	@Autowired
	private DemoDatasetLoader demoDataset;

	@Value("${spring.ai.vectorstore.pgvector.dimensions}")
	private int configuredDimensions;

	@Test
	void ingestsRetrievesAndAnalysesWithRealEmbeddings() {
		int measured = embeddingGateway.embed("dimension probe").length;
		log.info("Live embedding model {}: {} dimensions (configured: {})", embeddingGateway.modelId(), measured,
				configuredDimensions);
		assertThat(measured).isEqualTo(configuredDimensions);

		IngestionReport first = DemoKnowledgeBase.ingest(ingestion);
		IngestionReport second = DemoKnowledgeBase.ingest(ingestion);
		log.info("Live ingestion: {} documents, {} chunks", first.documents().size(),
				first.documents().stream().mapToInt(IngestionReport.DocumentResult::chunks).sum());
		assertThat(second.count(IngestionReport.Outcome.UNCHANGED)).isEqualTo(first.documents().size());

		List<RetrievedChunk> chunks = retrieval.retrieve(new KnowledgeQuery("ECOMMERCE", REQUEST.featureDescription()));
		log.info("Live retrieval: {}", chunks.stream().map(chunk -> chunk.chunkId() + " " + chunk.score()).toList());
		assertThat(chunks).hasSize(5)
			.anySatisfy(chunk -> assertThat(chunk.sectionTitle()).isEqualTo("Business rules › Loyalty programme"));

		demoDataset.load();
		RequirementContext context = agent.execute(REQUEST);

		List<ContextSource> documentSources = context.sources().stream().filter(ContextSource::isDocumentChunk).toList();
		log.info("Live RAG context discovery: {} sources ({} document chunks), {} facts ({} citing chunks), {} gaps, "
				+ "{} questions", context.sources().size(), documentSources.size(), context.confirmedFacts().size(),
				context.confirmedFacts()
					.stream()
					.filter(fact -> fact.sources().stream().anyMatch(ref -> ref.type() == SourceType.DOCUMENT_CHUNK))
					.count(),
				context.knowledgeGaps().size(), context.clarificationQuestions().size());
		assertThat(documentSources).hasSize(5);
		assertThat(context.knowledgeGaps()).isNotEmpty();
		assertThat(context.confirmedFacts()).allSatisfy(fact -> assertThat(fact.sources())
			.allSatisfy(reference -> assertThat(reference.excerpt()).isNotBlank()));
	}

}
