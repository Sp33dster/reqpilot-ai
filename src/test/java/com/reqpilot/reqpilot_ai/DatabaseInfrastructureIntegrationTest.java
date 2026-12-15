package com.reqpilot.reqpilot_ai;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class DatabaseInfrastructureIntegrationTest {

	@Autowired
	private JdbcClient jdbcClient;

	@Test
	void runsPostgresql17() {
		Integer majorVersion = jdbcClient.sql("SELECT current_setting('server_version_num')::int / 10000")
			.query(Integer.class)
			.single();

		assertThat(majorVersion).isEqualTo(17);
	}

	@Test
	void flywayAppliesAllMigrationsSuccessfully() {
		var appliedVersions = jdbcClient.sql("SELECT version FROM flyway_schema_history WHERE success ORDER BY installed_rank")
			.query(String.class)
			.list();

		assertThat(appliedVersions).containsExactly("1", "2", "3", "4", "5", "6", "7", "8", "9");
	}

	@Test
	void vectorStoreEmbeddingColumnHas1536Dimensions() {
		// For the pgvector type, atttypmod stores the declared number of dimensions.
		Integer dimensions = jdbcClient.sql("""
				SELECT atttypmod FROM pg_attribute
				WHERE attrelid = 'public.vector_store'::regclass AND attname = 'embedding'
				""").query(Integer.class).single();

		assertThat(dimensions).isEqualTo(1536);
	}

	@Test
	void vectorStoreHasNoApproximateIndex() {
		// V8 dropped the HNSW index: the small knowledge base is searched exactly.
		var vectorIndexes = jdbcClient
			.sql("SELECT indexname FROM pg_indexes WHERE tablename = 'vector_store' AND (indexdef ILIKE '%USING hnsw%' OR indexdef ILIKE '%USING ivfflat%')")
			.query(String.class)
			.list();

		assertThat(vectorIndexes).isEmpty();
	}

	@Test
	void vectorExtensionIsAvailable() {
		Double distance = jdbcClient.sql("SELECT '[1,0,0]'::vector <=> '[0,1,0]'::vector")
			.query(Double.class)
			.single();

		assertThat(distance).isEqualTo(1.0);
	}

}
