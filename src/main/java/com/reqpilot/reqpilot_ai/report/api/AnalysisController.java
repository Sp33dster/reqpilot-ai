package com.reqpilot.reqpilot_ai.report.api;

import com.reqpilot.reqpilot_ai.analysis.AnalysisOrchestrator;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.EngineeringReportAssembler;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Runs an analysis synchronously and returns its preliminary {@link EngineeringReport}. Lives in
 * the {@code report} module because it returns a report: {@code report} may depend on
 * {@code analysis}, not the other way round.
 */
@RestController
@RequestMapping("/api/v1/analyses")
@Tag(name = "Analyses", description = "Requirements analysis by the agent workflow")
class AnalysisController {

	static final String ANALYSIS_ID_HEADER = "X-Analysis-Id";

	static final String DEMO_REQUEST = """
			{
			  "projectId": "ECOMMERCE",
			  "featureArea": "LOYALTY",
			  "featureBrief": "Customers should be able to collect loyalty points for purchases and exchange them for discounts."
			}""";

	private final AnalysisOrchestrator orchestrator;

	private final EngineeringReportAssembler assembler;

	AnalysisController(AnalysisOrchestrator orchestrator, EngineeringReportAssembler assembler) {
		this.orchestrator = orchestrator;
		this.assembler = assembler;
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "Analyse a feature brief (preliminary, three agents)",
			description = """
					Runs Context Discovery, Business Analyst and Technical & QA in sequence against the \
					project's existing requirements in PostgreSQL. Synchronous; each agent makes one LLM call, \
					so a request can take minutes. The report is always PRELIMINARY: the Quality Reviewer \
					is not implemented yet. The analysis id is returned in the body and the X-Analysis-Id header.""")
	@ApiResponse(responseCode = "200", description = "Preliminary engineering report")
	@ApiResponse(responseCode = "400", description = "Invalid request",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Unknown project or feature area",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "502", description = "The AI service failed or its output was rejected",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<EngineeringReport> analyse(@io.swagger.v3.oas.annotations.parameters.RequestBody(
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = CreateAnalysisRequest.class),
					examples = @ExampleObject(name = "Loyalty programme (demo dataset)", value = DEMO_REQUEST))) @Valid
	@RequestBody CreateAnalysisRequest body) {
		AnalysisResult result = orchestrator.analyse(body.toAnalysisRequest());
		return ResponseEntity.ok()
			.header(ANALYSIS_ID_HEADER, result.analysisId().toString())
			.body(assembler.assemble(result));
	}

}
