package com.reqpilot.reqpilot_ai.report.api;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.report.AnalysisRun;
import com.reqpilot.reqpilot_ai.report.AnalysisService;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.MarkdownReportRenderer;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Analyses and their stored reports. {@code POST} runs an analysis synchronously, stores run and
 * report and returns the report; the {@code GET} endpoints read the history from PostgreSQL. The
 * JSON report is canonical; Markdown is rendered from the same stored report by
 * {@link MarkdownReportRenderer}. Lives in the {@code report} module because it returns reports:
 * {@code report} may depend on {@code analysis}, not the other way round.
 */
@RestController
@RequestMapping("/api/v1/analyses")
@Tag(name = "Analyses", description = "Requirements analysis by the agent workflow, with stored history")
class AnalysisController {

	static final String ANALYSIS_ID_HEADER = "X-Analysis-Id";

	static final String DEMO_REQUEST = """
			{
			  "projectId": "ECOMMERCE",
			  "featureArea": "LOYALTY",
			  "featureBrief": "Customers should be able to collect loyalty points for purchases and exchange them for discounts."
			}""";

	private static final MediaType MARKDOWN = MediaType.parseMediaType(MarkdownReportRenderer.MEDIA_TYPE);

	private static final MediaType MARKDOWN_UTF8 = new MediaType(MARKDOWN, StandardCharsets.UTF_8);

	private static final String DETAIL_DESCRIPTION = "summary: only cited sources; full: every source given to the agents";

	private final AnalysisService analyses;

	AnalysisController(AnalysisService analyses) {
		this.analyses = analyses;
	}

	@PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE,
			produces = { MediaType.APPLICATION_JSON_VALUE, MarkdownReportRenderer.MEDIA_TYPE })
	@Operation(summary = "Analyse a feature brief (four agents, quality gate) and store the result",
			description = """
					Stores the run (PENDING, then RUNNING) before the first LLM call, then runs Context \
					Discovery, Business Analyst, Technical & QA and Quality Reviewer in sequence against the \
					project's existing requirements in PostgreSQL and knowledge documents. Synchronous; each \
					agent makes one LLM call, so a request can take minutes. Java then runs the quality gate \
					(deterministic checks plus review findings) and decides the status: REVISION_REQUIRED, \
					NEEDS_CLARIFICATION or READY_FOR_REVIEW. Every status requires human review. The report and \
					the COMPLETED state are stored together; a failed execution (unknown project, AI call, \
					rejected output, structurally invalid report) is stored as FAILED and answered with problem \
					details. The Location header points to the stored run; the analysis id is also in the body \
					and the X-Analysis-Id header.

					Accept: application/json (default) returns the report as JSON, Accept: text/markdown as a \
					readable document. With detail=summary (default) the source context lists only the sources \
					the analysis cites; detail=full lists every source given to the agents.""")
	@ApiResponse(responseCode = "201", description = "Engineering report with status decided by the quality gate",
			content = { @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = EngineeringReport.class)),
					@Content(mediaType = MarkdownReportRenderer.MEDIA_TYPE, schema = @Schema(type = "string")) })
	@ApiResponse(responseCode = "400", description = "Invalid request",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Unknown project or feature area (stored as FAILED)",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "502",
			description = "The AI service failed, its output was rejected or the report is structurally invalid (stored as FAILED)",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<?> analyse(@io.swagger.v3.oas.annotations.parameters.RequestBody(
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = CreateAnalysisRequest.class),
					examples = @ExampleObject(name = "Loyalty programme (demo dataset)", value = DEMO_REQUEST))) @Valid
	@RequestBody CreateAnalysisRequest body,
			@Parameter(description = DETAIL_DESCRIPTION, schema = @Schema(allowableValues = { "summary", "full" }))
			@RequestParam(defaultValue = "summary") String detail,
			@Parameter(hidden = true) @RequestHeader(name = HttpHeaders.ACCEPT, required = false) @Nullable String accept) {
		ReportDetail reportDetail = parseDetail(detail);
		EngineeringReport report = analyses.analyse(body.toAnalysisRequest()).withDetail(reportDetail);
		var response = ResponseEntity.created(URI.create("/api/v1/analyses/" + report.analysisId()))
			.header(ANALYSIS_ID_HEADER, report.analysisId().toString());
		if (prefersMarkdown(accept)) {
			return response.contentType(MARKDOWN_UTF8).body(MarkdownReportRenderer.render(report));
		}
		return response.contentType(MediaType.APPLICATION_JSON).body(report);
	}

	@GetMapping(path = "/{analysisId}", produces = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "Get a stored analysis run",
			description = """
					Request, execution status (PENDING, RUNNING, COMPLETED, FAILED), report status, model ids, \
					prompt versions, stage metrics (duration, models, token counts when the provider reports \
					them) and, for a failed run, the sanitized failure. Survives application restarts.""")
	@ApiResponse(responseCode = "200", description = "The analysis run",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = AnalysisRun.class)))
	@ApiResponse(responseCode = "400", description = "The analysis id is not a UUID",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "404", description = "Unknown analysis id",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	AnalysisRun run(@PathVariable UUID analysisId) {
		return analyses.run(analysisId);
	}

	@GetMapping(path = "/{analysisId}/report", produces = MediaType.APPLICATION_JSON_VALUE)
	@Operation(summary = "Get the stored engineering report (JSON, canonical)")
	@ApiResponse(responseCode = "200", description = "The report",
			content = @Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
					schema = @Schema(implementation = EngineeringReport.class)))
	@ApiResponse(responseCode = "404", description = "Unknown analysis id",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The analysis has no report: it failed or has not completed",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	EngineeringReport report(@PathVariable UUID analysisId,
			@Parameter(description = DETAIL_DESCRIPTION, schema = @Schema(allowableValues = { "summary", "full" }))
			@RequestParam(defaultValue = "summary") String detail) {
		return analyses.report(analysisId, parseDetail(detail));
	}

	@GetMapping(path = "/{analysisId}/report/markdown", produces = MarkdownReportRenderer.MEDIA_TYPE)
	@Operation(summary = "Get the stored engineering report as Markdown",
			description = "Rendered deterministically in Java from the stored JSON report, with anchors per item "
					+ "and traceability links; no AI call.")
	@ApiResponse(responseCode = "200", description = "The report as Markdown",
			content = @Content(mediaType = MarkdownReportRenderer.MEDIA_TYPE, schema = @Schema(type = "string")))
	@ApiResponse(responseCode = "404", description = "Unknown analysis id",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	@ApiResponse(responseCode = "409", description = "The analysis has no report: it failed or has not completed",
			content = @Content(mediaType = MediaType.APPLICATION_PROBLEM_JSON_VALUE,
					schema = @Schema(implementation = ProblemDetail.class)))
	ResponseEntity<String> markdownReport(@PathVariable UUID analysisId,
			@Parameter(description = DETAIL_DESCRIPTION, schema = @Schema(allowableValues = { "summary", "full" }))
			@RequestParam(defaultValue = "summary") String detail) {
		return ResponseEntity.ok()
			.contentType(MARKDOWN_UTF8)
			.body(MarkdownReportRenderer.render(analyses.report(analysisId, parseDetail(detail))));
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
