package com.reqpilot.reqpilot_ai.report;

import java.util.List;
import java.util.Objects;

import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;
import com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import org.jspecify.annotations.Nullable;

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

		/** The LLM call failed or its answer could not be read. */
		AI_CALL_FAILED,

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
			// The gateway message may name hosts and deployments: only the type is stored.
			case LlmGatewayException gateway -> new AnalysisFailure(failedStage, Type.AI_CALL_FAILED,
					"The call to the AI service failed (" + gateway.getClass().getSimpleName() + ").", List.of());
			case ReportValidationFailedException invalidReport -> new AnalysisFailure(failedStage,
					Type.REPORT_VALIDATION_FAILED, "The assembled report is structurally invalid.",
					invalidReport.getIssues().stream().map(ValidationIssue::message).toList());
			case null -> new AnalysisFailure(failedStage, Type.UNEXPECTED_ERROR, "Unknown failure.", List.of());
			default -> new AnalysisFailure(failedStage, Type.UNEXPECTED_ERROR,
					"Unexpected " + cause.getClass().getName() + ".", List.of());
		};
	}

	private static String truncate(String value) {
		return value.length() <= MAX_MESSAGE_LENGTH ? value : value.substring(0, MAX_MESSAGE_LENGTH - 1) + "…";
	}

}
