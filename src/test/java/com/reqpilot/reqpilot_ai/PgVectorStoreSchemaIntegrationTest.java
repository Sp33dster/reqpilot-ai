package com.reqpilot.reqpilot_ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.ai.vectorstore.pgvector.PgVectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * Starts the real PgVectorStore with the production pgvector settings against the
 * Flyway-managed schema. Spring AI schema validation fails the context if the table
 * created by V2 does not match the configuration. The embedding model is mocked, so
 * no DIAL call is made.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = {
		"spring.ai.vectorstore.type=pgvector",
		"spring.ai.vectorstore.pgvector.initialize-schema=false",
		"spring.ai.vectorstore.pgvector.schema-validation=true",
		"spring.ai.vectorstore.pgvector.dimensions=1536",
		"spring.ai.vectorstore.pgvector.distance-type=cosine-distance" })
@ActiveProfiles("test")
class PgVectorStoreSchemaIntegrationTest {

	@MockitoBean
	private EmbeddingModel embeddingModel;

	@Autowired
	private VectorStore vectorStore;

	@Test
	void pgVectorStoreValidatesAgainstFlywaySchema() {
		assertThat(vectorStore).isInstanceOf(PgVectorStore.class);
	}

}
