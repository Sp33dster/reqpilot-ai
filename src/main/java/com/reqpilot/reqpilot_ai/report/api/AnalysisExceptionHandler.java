package com.reqpilot.reqpilot_ai.report.api;

import java.util.List;
import java.util.Map;

import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.analysis.AnalysisFailedException;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.report.AnalysisNotFoundException;
import com.reqpilot.reqpilot_ai.report.ReportNotAvailableException;
import com.reqpilot.reqpilot_ai.report.ReportValidationFailedException;
import com.reqpilot.reqpilot_ai.report.quality.ValidationIssue;
import com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 * <li>502: the LLM call failed, the model output was rejected by validation, or the assembled
 * report failed the structural checks of the quality gate;</li>
 * <li>500: anything else, without details.</li>
 * </ul>
 * Failed analyses carry {@code executionStatus = FAILED}, {@code analysisId} and, for a failed
 * stage, {@code failedStage} and {@code completedStages}.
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
			case LlmGatewayException gatewayFailure -> problem(HttpStatus.BAD_GATEWAY, "AI service call failed",
					"The call to the AI service failed.");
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

	private static ProblemDetail problem(HttpStatus status, String title, String detail) {
		ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
		problem.setTitle(title);
		return problem;
	}

}
