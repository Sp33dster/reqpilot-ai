package com.reqpilot.reqpilot_ai.shared.database;

import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.BeanFactory;
import org.springframework.beans.factory.ListableBeanFactory;
import org.springframework.boot.diagnostics.FailureAnalysis;
import org.springframework.boot.diagnostics.FailureAnalyzer;
import org.springframework.boot.jdbc.autoconfigure.JdbcConnectionDetails;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * Turns a PostgreSQL password authentication failure (SQLSTATE {@code 28P01}) at startup into
 * an actionable message. Unset {@code REQPILOT_DB_*} variables are otherwise reported as a login
 * attempt by a user literally named {@code ${REQPILOT_DB_USERNAME}}.
 *
 * <p>Distinguishes where the credentials came from: {@code spring.datasource.*} properties
 * (environment variables) or a service connection (Docker Compose, Testcontainers), in which
 * case the {@code REQPILOT_DB_*} variables are irrelevant and not reported.
 */
class DatabaseCredentialsFailureAnalyzer implements FailureAnalyzer {

	static final List<String> CREDENTIAL_VARIABLES = List.of("REQPILOT_DB_USERNAME", "REQPILOT_DB_PASSWORD");

	/** PostgreSQL SQLSTATE invalid_password. Other 28xxx codes (e.g. pg_hba.conf) are not about credentials. */
	private static final String INVALID_PASSWORD_SQL_STATE = "28P01";

	/** Spring Boot's package-private fallback used when no service connection supplies details. */
	private static final String PROPERTIES_CONNECTION_DETAILS = "PropertiesJdbcConnectionDetails";

	private final Environment environment;

	private final BeanFactory beanFactory;

	DatabaseCredentialsFailureAnalyzer(Environment environment, BeanFactory beanFactory) {
		this.environment = environment;
		this.beanFactory = beanFactory;
	}

	@Override
	public @Nullable FailureAnalysis analyze(Throwable failure) {
		SQLException authenticationFailure = findInvalidPassword(failure);
		if (authenticationFailure == null) {
			return null;
		}
		String description = "PostgreSQL rejected the database credentials: " + authenticationFailure.getMessage();
		if (credentialsFromServiceConnection()) {
			return new FailureAnalysis(description + System.lineSeparator()
					+ "The credentials were supplied by a service connection (Docker Compose or Testcontainers).",
					"""
							The Docker Compose volume was probably initialised with different POSTGRES_USER / \
							POSTGRES_PASSWORD values than the current .env. Recreate it with \
							'docker compose down -v' (this deletes local data) or change the role password \
							inside the database. See docs/local-development.md.""",
					failure);
		}
		List<String> missing = CREDENTIAL_VARIABLES.stream()
			.filter(name -> !StringUtils.hasText(environment.getProperty(name)))
			.toList();
		if (!missing.isEmpty()) {
			description += System.lineSeparator() + "Environment variables not set: " + missing;
		}
		return new FailureAnalysis(description, """
				Set REQPILOT_DB_USERNAME and REQPILOT_DB_PASSWORD for the Java process. \
				The .env file is read by Docker Compose only, not by the application. \
				See docs/local-development.md.""", failure);
	}

	private boolean credentialsFromServiceConnection() {
		if (!(beanFactory instanceof ListableBeanFactory listableBeanFactory)) {
			return false;
		}
		return Arrays.stream(listableBeanFactory.getBeanNamesForType(JdbcConnectionDetails.class, true, false))
			.map(name -> listableBeanFactory.getType(name, false))
			.filter(Objects::nonNull)
			.anyMatch(type -> !PROPERTIES_CONNECTION_DETAILS.equals(type.getSimpleName()));
	}

	private static @Nullable SQLException findInvalidPassword(Throwable failure) {
		for (Throwable current = failure; current != null; current = current.getCause()) {
			if (current instanceof SQLException sqlException
					&& INVALID_PASSWORD_SQL_STATE.equals(sqlException.getSQLState())) {
				return sqlException;
			}
		}
		return null;
	}

}
