package com.reqpilot.reqpilot_ai.shared.database;

import java.sql.SQLException;
import java.util.List;
import java.util.Set;

import org.jspecify.annotations.Nullable;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * Turns a PostgreSQL authentication failure at startup into an actionable message.
 * Unset {@code REQPILOT_DB_*} variables are otherwise reported as a login attempt by a
 * user literally named {@code ${REQPILOT_DB_USERNAME}}.
 */
class DatabaseCredentialsFailureAnalyzer implements FailureAnalyzer {

	static final List<String> CREDENTIAL_VARIABLES = List.of("REQPILOT_DB_USERNAME", "REQPILOT_DB_PASSWORD");

	/** PostgreSQL SQLSTATE codes: invalid_password, invalid_authorization_specification. */
	private static final Set<String> AUTHENTICATION_SQL_STATES = Set.of("28P01", "28000");

	private final Environment environment;

	DatabaseCredentialsFailureAnalyzer(Environment environment) {
		this.environment = environment;
	}

	@Override
	public @Nullable FailureAnalysis analyze(Throwable failure) {
		SQLException authenticationFailure = findAuthenticationFailure(failure);
		if (authenticationFailure == null) {
			return null;
		}
		List<String> missing = CREDENTIAL_VARIABLES.stream()
			.filter(name -> !StringUtils.hasText(environment.getProperty(name)))
			.toList();
		String description = "PostgreSQL rejected the database credentials: " + authenticationFailure.getMessage()
				+ (missing.isEmpty() ? "" : System.lineSeparator() + "Environment variables not set: " + missing);
		String action = """
				Set REQPILOT_DB_USERNAME and REQPILOT_DB_PASSWORD for the Java process. \
				The .env file is read by Docker Compose only, not by the application.
				If the Docker Compose volume was initialised with different credentials, \
				recreate it with 'docker compose down -v' (this deletes local data).
				See docs/local-development.md.""";
		return new FailureAnalysis(description, action, failure);
	}

	private static @Nullable SQLException findAuthenticationFailure(Throwable failure) {
		for (Throwable current = failure; current != null; current = current.getCause()) {
			if (current instanceof SQLException sqlException
					&& AUTHENTICATION_SQL_STATES.contains(sqlException.getSQLState())) {
				return sqlException;
			}
		}
		return null;
	}

}
