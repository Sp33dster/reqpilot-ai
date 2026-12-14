package com.reqpilot.reqpilot_ai.knowledge.internal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.reqpilot.reqpilot_ai.knowledge.DocumentType;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeIngestionService;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeQuery;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeRetrievalPort;
import com.reqpilot.reqpilot_ai.knowledge.persistence.KnowledgeDocumentRepository;
import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import org.junit.jupiter.api.Test;

import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Wiring and settings of the knowledge module from the real {@code application.yaml}, without a
 * database: collaborators are mocks, and creating the beans must call no embedding model.
 */
class KnowledgeConfigurationTest {

	private final EmbeddingGateway embeddingGateway = mock(EmbeddingGateway.class);

	private final ApplicationContextRunner runner = new ApplicationContextRunner()
		.withInitializer(new ConfigDataApplicationContextInitializer())
		.withUserConfiguration(KnowledgeConfiguration.class)
		.withBean(VectorStore.class, () -> mock(VectorStore.class))
		.withBean(EmbeddingGateway.class, () -> embeddingGateway)
		.withBean(KnowledgeDocumentRepository.class, () -> mock(KnowledgeDocumentRepository.class))
		.withBean(PlatformTransactionManager.class, () -> mock(PlatformTransactionManager.class));

	@Test
	void bindsTheDefaultsFromApplicationYaml() {
		runner.run(context -> {
			KnowledgeProperties properties = context.getBean(KnowledgeProperties.class);
			assertThat(properties.enabled()).isTrue();
			assertThat(properties.chunking().maxTokens()).isEqualTo(400);
			assertThat(properties.chunking().overlapTokens()).isEqualTo(50);
			assertThat(properties.retrieval().topK()).isEqualTo(5);
			assertThat(properties.retrieval().documentTypes()).isEmpty();
			assertThat(context).hasSingleBean(KnowledgeIngestionService.class)
				.getBean(KnowledgeRetrievalPort.class)
				.isInstanceOf(PgVectorKnowledgeRetrieval.class);
			verifyNoInteractions(embeddingGateway);
		});
	}

	@Test
	void bindsDocumentTypeFilters() {
		runner.withPropertyValues("reqpilot.knowledge.retrieval.document-types=BUSINESS_RULES,QUALITY_STANDARD")
			.run(context -> assertThat(context.getBean(KnowledgeProperties.class).retrieval().documentTypes())
				.containsExactly(DocumentType.BUSINESS_RULES, DocumentType.QUALITY_STANDARD));
	}

	@Test
	void rejectsAnOverlapThatIsNotSmallerThanTheChunk() {
		runner.withPropertyValues("reqpilot.knowledge.chunking.max-tokens=100",
				"reqpilot.knowledge.chunking.overlap-tokens=100")
			.run(context -> assertThat(context).hasFailed()
				.getFailure()
				.rootCause()
				.hasMessageContaining("overlap-tokens must be smaller than max-tokens"));
	}

	@Test
	void disabledKnowledgeHasNoIngestionAndRetrievesNothing() {
		runner.withPropertyValues("reqpilot.knowledge.enabled=false").run(context -> {
			assertThat(context).doesNotHaveBean(KnowledgeIngestionService.class);
			assertThat(context.getBean(KnowledgeRetrievalPort.class).retrieve(new KnowledgeQuery("ECOMMERCE", "Brief")))
				.isEmpty();
			verifyNoInteractions(embeddingGateway);
		});
	}

}
