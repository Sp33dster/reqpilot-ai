package com.reqpilot.reqpilot_ai.shared.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.sql.SQLException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.mock.env.MockEnvironment;

class DatabaseCredentialsFailureAnalyzerTest {

	private static final SQLException INVALID_PASSWORD = new SQLException("password authentication failed", "28P01");

	private final DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();

	@Test
	void reportsMissingCredentialVariablesOnAuthenticationFailure() {
		var analyzer = new DatabaseCredentialsFailureAnalyzer(new MockEnvironment(), beanFactory);

		FailureAnalysis analysis = analyzer.analyze(new IllegalStateException("startup failed", INVALID_PASSWORD));

		assertThat(analysis).isNotNull();
		assertThat(analysis.getDescription()).contains("REQPILOT_DB_USERNAME", "REQPILOT_DB_PASSWORD");
		assertThat(analysis.getAction()).contains("REQPILOT_DB_USERNAME", ".env");
	}

	@Test
	void omitsMissingVariablesWhenCredentialsAreSet() {
		var environment = new MockEnvironment().withProperty("REQPILOT_DB_USERNAME", "reqpilot")
			.withProperty("REQPILOT_DB_PASSWORD", "secret");
		var analyzer = new DatabaseCredentialsFailureAnalyzer(environment, beanFactory);

		FailureAnalysis analysis = analyzer.analyze(INVALID_PASSWORD);

		assertThat(analysis).isNotNull();
		assertThat(analysis.getDescription()).doesNotContain("Environment variables not set");
	}

	@Test
	void pointsToComposeVolumeWhenCredentialsComeFromServiceConnection() {
		beanFactory.registerSingleton("dockerComposeJdbcConnectionDetails", mock(JdbcConnectionDetails.class));
		var analyzer = new DatabaseCredentialsFailureAnalyzer(new MockEnvironment(), beanFactory);

		FailureAnalysis analysis = analyzer.analyze(INVALID_PASSWORD);

		assertThat(analysis).isNotNull();
		assertThat(analysis.getDescription()).contains("service connection")
			.doesNotContain("Environment variables not set");
		assertThat(analysis.getAction()).contains("docker compose down -v").doesNotContain("REQPILOT_DB_USERNAME");
	}

	@ParameterizedTest
	@ValueSource(strings = { "28000", "42601", "08001" })
	void ignoresOtherSqlFailures(String sqlState) {
		var analyzer = new DatabaseCredentialsFailureAnalyzer(new MockEnvironment(), beanFactory);

		FailureAnalysis analysis = analyzer.analyze(new SQLException("not a password problem", sqlState));

		assertThat(analysis).isNull();
	}

}
