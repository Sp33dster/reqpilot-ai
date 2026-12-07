package com.reqpilot.reqpilot_ai.shared.database;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;

import org.junit.jupiter.api.Test;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.mock.env.MockEnvironment;

class DatabaseCredentialsFailureAnalyzerTest {

	private static final SQLException INVALID_PASSWORD = new SQLException("password authentication failed", "28P01");

	@Test
	void reportsMissingCredentialVariablesOnAuthenticationFailure() {
		var analyzer = new DatabaseCredentialsFailureAnalyzer(new MockEnvironment());

		FailureAnalysis analysis = analyzer.analyze(new IllegalStateException("startup failed", INVALID_PASSWORD));

		assertThat(analysis).isNotNull();
		assertThat(analysis.getDescription()).contains("REQPILOT_DB_USERNAME", "REQPILOT_DB_PASSWORD");
		assertThat(analysis.getAction()).contains(".env", "docker compose down -v");
	}

	@Test
	void omitsMissingVariablesWhenCredentialsAreSet() {
		var environment = new MockEnvironment().withProperty("REQPILOT_DB_USERNAME", "reqpilot")
			.withProperty("REQPILOT_DB_PASSWORD", "secret");
		var analyzer = new DatabaseCredentialsFailureAnalyzer(environment);

		FailureAnalysis analysis = analyzer.analyze(INVALID_PASSWORD);

		assertThat(analysis).isNotNull();
		assertThat(analysis.getDescription()).doesNotContain("Environment variables not set");
	}

	@Test
	void ignoresNonAuthenticationSqlFailures() {
		var analyzer = new DatabaseCredentialsFailureAnalyzer(new MockEnvironment());

		FailureAnalysis analysis = analyzer.analyze(new SQLException("syntax error", "42601"));

		assertThat(analysis).isNull();
	}

}
