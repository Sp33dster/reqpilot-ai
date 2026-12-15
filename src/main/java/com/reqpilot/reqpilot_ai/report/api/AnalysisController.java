package com.reqpilot.reqpilot_ai.report.api;

import java.util.List;

import com.reqpilot.reqpilot_ai.analysis.AnalysisOrchestrator;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.EngineeringReportAssembler;
import com.reqpilot.reqpilot_ai.report.EngineeringReportMarkdown;
import com.reqpilot.reqpilot_ai.report.ReportDetail;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.jspecify.annotations.Nullable;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Runs an analysis synchronously and returns its preliminary {@link EngineeringReport}, as JSON or,
 * for {@code Accept: text/markdown}, as a readable Markdown document. Lives in the {@code report}
 * module because it returns a report: {@code report} may depend on {@code analysis}, not the other
 * way round.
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

	private static final MediaType MARKDOWN = MediaType.parseMediaType(EngineeringReportMarkdown.MEDIA_TYPE);

	private final AnalysisOrchestrator orchestrator;

	private final EngineeringReportAssembler assembler;

	AnalysisController(AnalysisOrchestrator orchestrator, EngineeringReportAssembler assembler) {
		this.orchestrator = orchestrator;
		this.assembler = assembler;
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE,
			produces = { MediaType.APPLICATION_JSON_VALUE, EngineeringReportMarkdown.MEDIA_TYPE })
	@Operation(summary = "Analyse a feature brief (four agents, quality gate)",
			description = """
					Runs Context Discovery, Business Analyst, Technical & QA and Quality Reviewer in sequence \
					against the project's existing requirements in PostgreSQL and knowledge documents. \
					Synchronous; each agent makes one LLM call, so a request can take minutes. The Quality \
					Reviewer's findings are listed in qualityReview; they do not change the generated items. \
					Java then runs the quality gate (deterministic checks plus review findings) and decides the \
					status: REVISION_REQUIRED, NEEDS_CLARIFICATION or READY_FOR_REVIEW. Every status requires \
					human review. A failed execution (AI call, rejected output, structurally invalid report) \
					answers with problem details and executionStatus FAILED. The analysis id is returned in \
					the body and the X-Analysis-Id header.

					Accept: application/json (default) returns the report as JSON, Accept: text/markdown as a \
					readable document. With detail=summary (default) the source context lists only the sources \
					the analysis cites; detail=full lists every source given to the agents.""")
	@ApiResponse(responseCode = "200", description = "Engineering report with status decided by the quality gate",
			content = { @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = EngineeringReport.class)),
					@Content(mediaType = EngineeringReportMarkdown.MEDIA_TYPE, schema = @Schema(type = "string")) })
	@ApiResponse(responseCode = "400", description = "Invalid request",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Unknown project or feature area",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "502", description = "The AI service failed, its output was rejected or the report is structurally invalid",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<?> analyse(@io.swagger.v3.oas.annotations.parameters.RequestBody(
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = CreateAnalysisRequest.class),
					examples = @ExampleObject(name = "Loyalty programme (demo dataset)", value = DEMO_REQUEST))) @Valid
	@RequestBody CreateAnalysisRequest body,
			@Parameter(description = "summary: only cited sources; full: every source given to the agents",
					schema = @Schema(allowableValues = { "summary", "full" })) @RequestParam(
							defaultValue = "summary") String detail,
			@Parameter(hidden = true) @RequestHeader(name = HttpHeaders.ACCEPT, required = false) @Nullable String accept) {
		ReportDetail reportDetail = parseDetail(detail);
		AnalysisResult result = orchestrator.analyse(body.toAnalysisRequest());
		EngineeringReport report = assembler.assemble(result, reportDetail);
		var response = ResponseEntity.ok().header(ANALYSIS_ID_HEADER, result.analysisId().toString());
		if (prefersMarkdown(accept)) {
			return response.contentType(new MediaType(MARKDOWN, java.nio.charset.StandardCharsets.UTF_8))
				.body(EngineeringReportMarkdown.render(report));
		}
		return response.contentType(MediaType.APPLICATION_JSON).body(report);
	}

	/** Checked before the analysis, so a typo costs no LLM calls. */
	private static ReportDetail parseDetail(String detail) {
		try {
			return ReportDetail.parse(detail);
		}
		catch (IllegalArgumentException ex) {
			throw new InvalidAnalysisRequestException(ex.getMessage());
		}
	}

	/** True if text/markdown is named explicitly and ranks before JSON; wildcards mean JSON. */
	static boolean prefersMarkdown(@Nullable String accept) {
		if (accept == null || accept.isBlank()) {
			return false;
		}
		List<MediaType> accepted = new java.util.ArrayList<>(MediaType.parseMediaTypes(accept));
		MimeTypeUtils.sortBySpecificity(accepted);
		accepted.sort(java.util.Comparator.comparingDouble(MediaType::getQualityValue).reversed());
		for (MediaType type : accepted) {
			if (type.getQualityValue() == 0) {
				continue;
			}
			if (!type.isWildcardType() && !type.isWildcardSubtype() && type.isCompatibleWith(MARKDOWN)) {
				return true;
			}
			if (type.isCompatibleWith(MediaType.APPLICATION_JSON)) {
				return false;
			}
		}
		return false;
	}

}
