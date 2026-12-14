package com.reqpilot.reqpilot_ai.knowledge;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;

import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Spring context for knowledge tests: Testcontainers pgvector, the real {@code PgVectorStore} with
 * the production settings, knowledge enabled and a {@link DeterministicEmbeddingGateway}. Spring AI's
 * {@link EmbeddingModel} is a mock (the store needs one); the knowledge module must never call it.
 * No DIAL credentials, no network. All classes using this annotation share one cached context.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
@Import({ TestcontainersConfiguration.class, KnowledgeIntegrationTest.Embeddings.class })
@SpringBootTest(properties = { "spring.ai.vectorstore.type=pgvector", "reqpilot.knowledge.enabled=true" })
@ActiveProfiles("test")
@MockitoBean(types = EmbeddingModel.class)
public @interface KnowledgeIntegrationTest {

	@TestConfiguration(proxyBeanMethods = false)
	class Embeddings {

		@Bean
		DeterministicEmbeddingGateway deterministicEmbeddingGateway(
				@Value("${spring.ai.vectorstore.pgvector.dimensions}") int dimensions) {
			return new DeterministicEmbeddingGateway(dimensions);
		}

	}

}
