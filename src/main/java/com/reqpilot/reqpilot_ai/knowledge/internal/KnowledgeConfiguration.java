package com.reqpilot.reqpilot_ai.knowledge.internal;

import java.util.List;

import com.reqpilot.reqpilot_ai.knowledge.KnowledgeIngestionService;
import com.reqpilot.reqpilot_ai.knowledge.KnowledgeRetrievalPort;
import com.reqpilot.reqpilot_ai.knowledge.persistence.KnowledgeDocumentRepository;
import com.reqpilot.reqpilot_ai.shared.llm.EmbeddingGateway;
import org.slf4j.LoggerFactory;

import org.springframework.ai.tokenizer.JTokkitTokenCountEstimator;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Wires the knowledge module. With {@code reqpilot.knowledge.enabled=true} (default) ingestion and
 * pgvector retrieval need a {@link VectorStore} and an {@link EmbeddingGateway}; creating the beans
 * calls no model. With {@code false} (the "test" profile) there is no ingestion and retrieval
 * returns no chunks, so the agents work on requirements only.
 */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(KnowledgeProperties.class)
class KnowledgeConfiguration {

	@Configuration(proxyBeanMethods = false)
	@ConditionalOnProperty(name = "reqpilot.knowledge.enabled", havingValue = "true", matchIfMissing = true)
	static class Enabled {

		@Bean
		KnowledgeVectorStore knowledgeVectorStore(VectorStore vectorStore) {
			return new KnowledgeVectorStore(vectorStore);
		}

		@Bean
		KnowledgeIngestionService knowledgeIngestionService(KnowledgeProperties properties,
				EmbeddingGateway embeddingGateway, KnowledgeVectorStore vectorStore,
				KnowledgeDocumentRepository repository, PlatformTransactionManager transactionManager,
				@Value("${spring.ai.vectorstore.pgvector.dimensions}") int dimensions) {
			var chunker = new MarkdownChunker(new JTokkitTokenCountEstimator(), properties.chunking().maxTokens(),
					properties.chunking().overlapTokens());
			return new KnowledgeIngestionService(chunker, embeddingGateway, vectorStore, repository,
					new TransactionTemplate(transactionManager), dimensions);
		}

		@Bean
		KnowledgeRetrievalPort pgVectorKnowledgeRetrieval(KnowledgeProperties properties,
				EmbeddingGateway embeddingGateway, KnowledgeVectorStore vectorStore, KnowledgeDocumentRepository repository,
				@Value("${spring.ai.vectorstore.pgvector.dimensions}") int dimensions) {
			return new PgVectorKnowledgeRetrieval(embeddingGateway, vectorStore, repository, properties.retrieval().topK(),
					properties.retrieval().documentTypes(), dimensions);
		}

	}

	@Configuration(proxyBeanMethods = false)
	@ConditionalOnProperty(name = "reqpilot.knowledge.enabled", havingValue = "false")
	static class Disabled {

		@Bean
		KnowledgeRetrievalPort disabledKnowledgeRetrieval() {
			LoggerFactory.getLogger(KnowledgeConfiguration.class)
				.info("Knowledge retrieval is disabled (reqpilot.knowledge.enabled=false): agents get no document chunks");
			return query -> List.of();
		}

	}

}
