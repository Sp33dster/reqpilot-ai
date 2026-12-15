package com.reqpilot.reqpilot_ai.report.api;

import java.util.List;
import java.util.Map;

import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.analysis.AnalysisFailedException;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.report.AnalysisFailure;
import com.reqpilot.reqpilot_ai.report.AnalysisNotFoundException;
import com.reqpilot.reqpilot_ai.report.AnalysisStorageException;
import com.reqpilot.reqpilot_ai.report.ReportNotAvailableException;
import com.reqpilot.reqpilot_ai.report.ReportValidationFailedException;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;
import com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException.Reason;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/**
 * Maps analysis errors to RFC 9457 problem details ({@code application/problem+json}).
 *
 * <ul>
 * <li>400: invalid body (Bean Validation, with the failing fields; domain preconditions) or
 * unreadable JSON;</li>
 * <li>404: unknown project or feature area; unknown analysis id;</li>
 * <li>409: the analysis exists but has no report (failed or not completed);</li>
 * <li>502: the AI service rejected the credentials (401/403) or the request, its answer was
 * unreadable (malformed JSON), the model output was rejected by validation (unknown references,
 * missing fields), or the assembled report failed the structural checks of the quality gate;</li>
 * <li>503: the AI service is rate limited, unavailable or not configured, or the database failed
 * ({@code retryable = true});</li>
 * <li>504: the AI service did not answer in time;</li>
 * <li>500: anything else, without details.</li>
 * </ul>
 * Failed analyses carry {@code executionStatus = FAILED}, {@code analysisId} and, for a failed
 * stage, {@code failedStage} and {@code completedStages}; failed AI calls {@code aiFailure} (the
 * {@link Reason}) and {@code retryable}.
 * Responses never contain prompts, model output, provider bodies or rejected input values.
 */
@RestControllerAdvice(assignableTypes = AnalysisController.class)
class AnalysisExceptionHandler extends ResponseEntityExceptionHandler {

	private static final Logger log = LoggerFactory.getLogger(AnalysisExceptionHandler.class);

	@Override
	protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
			HttpHeaders headers, HttpStatusCode status, WebRequest request) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, "The request has invalid fields.");
		problem.setTitle("Invalid request");
		List<Map<String, String>> errors = ex.getBindingResult()
			.getFieldErrors()
			.stream()
			.map(error -> Map.of("field", error.getField(), "message", String.valueOf(error.getDefaultMessage())))
			.toList();
		problem.setProperty("errors", errors);
		log.warn("Analysis request rejected with HTTP 400: invalid fields {}",
				errors.stream().map(error -> error.get("field")).toList());
		return handleExceptionInternal(ex, problem, headers, status, request);
	}

	@ExceptionHandler(InvalidAnalysisRequestException.class)
	ResponseEntity<ProblemDetail> handleInvalidRequest(InvalidAnalysisRequestException ex) {
		ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Invalid request", ex.getMessage());
		log.warn("Analysis request rejected with HTTP 400: {}", ex.getMessage());
		return ResponseEntity.status(problem.getStatus()).body(problem);
	}

	@ExceptionHandler(AnalysisFailedException.class)
	ResponseEntity<ProblemDetail> handleAnalysisFailed(AnalysisFailedException ex) {
		ProblemDetail problem = switch (ex.getCause()) {
			case RequirementNotFoundException notFound -> {
				log.warn("Analysis {}: {}. Hint: the ECOMMERCE demo dataset is loaded only when the application "
						+ "runs with the 'demo' profile.", ex.getAnalysisId(), notFound.getMessage());
				yield problem(HttpStatus.NOT_FOUND, "Project or feature area not found", notFound.getMessage());
			}
			case AgentOutputValidationException invalid -> {
				ProblemDetail detail = problem(HttpStatus.BAD_GATEWAY, "AI output rejected",
						"The output of " + invalid.getAgentName() + " failed validation.");
				detail.setProperty("violations", invalid.getViolations());
				yield detail;
			}
			case LlmGatewayException gatewayFailure -> gatewayProblem(gatewayFailure.getReason());
			case DataAccessException database -> {
				log.error("Analysis {}: database failure at stage {}: {}{}", ex.getAnalysisId(), ex.getFailedStage(),
						database.getClass().getName(), AnalysisFailure.sqlState(database));
				yield databaseProblem();
			}
			case null, default -> {
				log.error("Analysis {} failed at stage {}", ex.getAnalysisId(), ex.getFailedStage(), ex);
				yield problem(HttpStatus.INTERNAL_SERVER_ERROR, "Analysis failed", "The analysis failed unexpectedly.");
			}
		};
		problem.setProperty("executionStatus", ExecutionStatus.FAILED);
		problem.setProperty("analysisId", ex.getAnalysisId());
		problem.setProperty("failedStage", ex.getFailedStage());
		problem.setProperty("completedStages", ex.getCompletedStages());
		log.warn("Analysis {} answered HTTP {} ({}): stage {} failed after {} completed stages", ex.getAnalysisId(),
				problem.getStatus(), problem.getTitle(), ex.getFailedStage(), ex.getCompletedStages().size());
		return ResponseEntity.status(problem.getStatus())
			.header(AnalysisController.ANALYSIS_ID_HEADER, ex.getAnalysisId().toString())
			.body(problem);
	}

	@ExceptionHandler(AnalysisStorageException.class)
	ResponseEntity<ProblemDetail> handleStorageFailure(AnalysisStorageException ex) {
		log.error("Analysis {}: result could not be stored: {}", ex.getAnalysisId(), ex.getMessage());
		ProblemDetail problem = databaseProblem();
		problem.setProperty("analysisId", ex.getAnalysisId());
		return ResponseEntity.status(problem.getStatus())
			.header(AnalysisController.ANALYSIS_ID_HEADER, ex.getAnalysisId().toString())
			.body(problem);
	}

	/** Database down before a run was stored, or while reading the history. */
	@ExceptionHandler(DataAccessException.class)
	ResponseEntity<ProblemDetail> handleDatabaseFailure(DataAccessException ex) {
		// Type and SQLState only: SQL exception messages may quote row values.
		log.error("Database failure: {}{}", ex.getClass().getName(), AnalysisFailure.sqlState(ex));
		ProblemDetail problem = databaseProblem();
		return ResponseEntity.status(problem.getStatus()).body(problem);
	}

	/** Anything else: a problem detail without details instead of the container's error page. */
	@ExceptionHandler(Exception.class)
	ResponseEntity<ProblemDetail> handleUnexpected(Exception ex) {
		log.error("Analysis request failed unexpectedly: {}", ex.getClass().getName(), ex);
		return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
			.body(problem(HttpStatus.INTERNAL_SERVER_ERROR, "Internal error", "The request failed unexpectedly."));
	}

	@ExceptionHandler(AnalysisNotFoundException.class)
	ResponseEntity<ProblemDetail> handleUnknownAnalysis(AnalysisNotFoundException ex) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
			.body(problem(HttpStatus.NOT_FOUND, "Analysis not found", ex.getMessage()));
	}

	@ExceptionHandler(ReportNotAvailableException.class)
	ResponseEntity<ProblemDetail> handleReportNotAvailable(ReportNotAvailableException ex) {
		ProblemDetail problem = problem(HttpStatus.CONFLICT, "Report not available", ex.getMessage());
		problem.setProperty("analysisId", ex.getAnalysisId());
		problem.setProperty("executionStatus", ex.getExecutionStatus());
		return ResponseEntity.status(HttpStatus.CONFLICT)
			.header(AnalysisController.ANALYSIS_ID_HEADER, ex.getAnalysisId().toString())
			.body(problem);
	}

	@ExceptionHandler(ReportValidationFailedException.class)
	ResponseEntity<ProblemDetail> handleInvalidReport(ReportValidationFailedException ex) {
		ProblemDetail problem = problem(HttpStatus.BAD_GATEWAY, "Report failed validation",
				"The agents completed, but the assembled report is structurally invalid.");
		problem.setProperty("executionStatus", ExecutionStatus.FAILED);
		problem.setProperty("analysisId", ex.getAnalysisId());
		problem.setProperty("violations", ex.getIssues().stream().map(ValidationIssue::message).toList());
		log.warn("Analysis {} answered HTTP 502 (Report failed validation): {} issues: {}", ex.getAnalysisId(),
				ex.getIssues().size(), ex.getIssues().stream().map(ValidationIssue::message).toList());
		return ResponseEntity.status(problem.getStatus())
			.header(AnalysisController.ANALYSIS_ID_HEADER, ex.getAnalysisId().toString())
			.body(problem);
	}

	/**
	 * Client-facing status of a failed AI call: 503 for transient unavailability (rate limit, outage,
	 * no provider configured), 504 for a timeout, 502 for a rejected call or unreadable answer. The
	 * detail names the failure class only, never the provider message.
	 */
	static ProblemDetail gatewayProblem(Reason reason) {
		HttpStatus status = switch (reason) {
			case RATE_LIMITED, UNAVAILABLE, NOT_CONFIGURED -> HttpStatus.SERVICE_UNAVAILABLE;
			case TIMEOUT -> HttpStatus.GATEWAY_TIMEOUT;
			case AUTHENTICATION, AUTHORIZATION, INVALID_RESPONSE, REQUEST_REJECTED, UNKNOWN -> HttpStatus.BAD_GATEWAY;
		};
		String title = switch (reason) {
			case AUTHENTICATION, AUTHORIZATION -> "AI service access denied";
			case RATE_LIMITED -> "AI service rate limit exceeded";
			case UNAVAILABLE -> "AI service unavailable";
			case TIMEOUT -> "AI service timeout";
			case INVALID_RESPONSE -> "AI output unreadable";
			case NOT_CONFIGURED -> "AI service not configured";
			case REQUEST_REJECTED, UNKNOWN -> "AI service call failed";
		};
		ProblemDetail problem = problem(status, title,
				"The call to the AI service failed: " + AnalysisFailure.describe(reason) + ".");
		problem.setProperty("aiFailure", reason);
		problem.setProperty("retryable", reason.isTransient());
		return problem;
	}

	private static ProblemDetail databaseProblem() {
		ProblemDetail problem = problem(HttpStatus.SERVICE_UNAVAILABLE, "Database unavailable",
				"The analysis history database could not be reached or rejected the operation.");
		problem.setProperty("retryable", true);
		return problem;
	}

	private static ProblemDetail problem(HttpStatus status, String title, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(title);
		return problem;
	}

}
