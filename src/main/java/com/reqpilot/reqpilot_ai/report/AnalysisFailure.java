package com.reqpilot.reqpilot_ai.report;

import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;
import com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException.Reason;
import org.jspecify.annotations.Nullable;

import org.springframework.dao.DataAccessException;

/**
 * Sanitized description of a failed execution, safe to store and to show: a fixed type, a message
 * that names ids, fields and exception types only, and validation violations (fields and ids by
 * contract). Never prompts, model output, provider response bodies or credentials.
 *
 * @param failedStage the stage that failed; {@code null} if the failure happened after the agents
 * (report validation, persistence)
 */
public record AnalysisFailure(@Nullable AnalysisStage failedStage, Type type, String message,
		List<String> violations) {

	static final int MAX_MESSAGE_LENGTH = 500;

	static final int MAX_VIOLATIONS = 100;

	public AnalysisFailure {
		Objects.requireNonNull(type, "type must not be null");
		message = truncate(Objects.requireNonNull(message, "message must not be null"));
		violations = violations.stream().limit(MAX_VIOLATIONS).map(AnalysisFailure::truncate).toList();
	}

	public enum Type {

		/** Unknown project or feature area. */
		PROJECT_NOT_FOUND,

		/** The output of an agent was rejected by deterministic validation. */
		AI_OUTPUT_REJECTED,

		/** The model answered, but the answer is empty or not readable as the requested JSON. */
		AI_OUTPUT_UNREADABLE,

		/** The LLM call failed (authentication, rate limit, timeout, unavailable, ...); see the message. */
		AI_CALL_FAILED,

		/** A database operation failed (only stored when the database is reachable again). */
		DATABASE_ERROR,

		/** The application stopped while the run was pending or running. */
		INTERRUPTED,

		/** The agents completed, but the assembled report is structurally invalid. */
		REPORT_VALIDATION_FAILED,

		/** Anything else; only the exception type is kept. */
		UNEXPECTED_ERROR

	}

	/** Maps a failure cause to its sanitized form. */
	public static AnalysisFailure of(@Nullable AnalysisStage failedStage, @Nullable Throwable cause) {
		return switch (cause) {
			case RequirementNotFoundException notFound ->
				new AnalysisFailure(failedStage, Type.PROJECT_NOT_FOUND, notFound.getMessage(), List.of());
			case AgentOutputValidationException invalid -> new AnalysisFailure(failedStage, Type.AI_OUTPUT_REJECTED,
					"The output of " + invalid.getAgentName() + " failed validation.", invalid.getViolations());
			// The gateway message may name hosts and deployments: only the classification is stored.
			case LlmGatewayException gateway when gateway.getReason() == Reason.INVALID_RESPONSE ->
				new AnalysisFailure(failedStage, Type.AI_OUTPUT_UNREADABLE,
						"The AI answer was empty or not valid JSON for the expected structure.", List.of());
			case LlmGatewayException gateway -> new AnalysisFailure(failedStage, Type.AI_CALL_FAILED,
					"The call to the AI service failed: " + describe(gateway.getReason()) + " ("
							+ gateway.getReason() + ").",
					List.of());
			// SQL exception messages may quote row values (the brief, report content): type and SQLState only.
			case DataAccessException database -> new AnalysisFailure(failedStage, Type.DATABASE_ERROR,
					"A database operation failed (" + database.getClass().getSimpleName() + sqlState(database) + ").",
					List.of());
			case ReportValidationFailedException invalidReport -> new AnalysisFailure(failedStage,
					Type.REPORT_VALIDATION_FAILED, "The assembled report is structurally invalid.",
					invalidReport.getIssues().stream().map(ValidationIssue::message).toList());
			case null -> new AnalysisFailure(failedStage, Type.UNEXPECTED_ERROR, "Unknown failure.", List.of());
			default -> new AnalysisFailure(failedStage, Type.UNEXPECTED_ERROR,
					"Unexpected " + cause.getClass().getName() + ".", List.of());
		};
	}

	/** The failure of a run that was pending or running when the application stopped. */
	public static AnalysisFailure interrupted() {
		return new AnalysisFailure(null, Type.INTERRUPTED,
				"The application stopped before the analysis finished. Start a new analysis.", List.of());
	}

	/** Safe, human-readable description of a gateway failure class, also used in API responses. */
	public static String describe(Reason reason) {
		return switch (reason) {
			case AUTHENTICATION -> "the AI service rejected the configured credentials (HTTP 401)";
			case AUTHORIZATION -> "the configured credentials have no access to the model (HTTP 403)";
			case RATE_LIMITED -> "the rate limit or quota of the AI service is exceeded (HTTP 429)";
			case UNAVAILABLE -> "the AI service is unavailable or not reachable";
			case TIMEOUT -> "the AI service did not answer in time";
			case INVALID_RESPONSE -> "the AI service returned an unreadable answer";
			case REQUEST_REJECTED -> "the AI service rejected the request";
			case NOT_CONFIGURED -> "no AI service is configured";
			case UNKNOWN -> "the AI call failed";
		};
	}

	/** {@code ", SQLState 08001"}, or empty. */
	public static String sqlState(DataAccessException failure) {
		return failure.getMostSpecificCause() instanceof SQLException sql && sql.getSQLState() != null
				? ", SQLState " + sql.getSQLState() : "";
	}

	private static String truncate(String value) {
		return value.length() <= MAX_MESSAGE_LENGTH ? value : value.substring(0, MAX_MESSAGE_LENGTH - 1) + "…";
	}

}
