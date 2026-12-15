package com.reqpilot.reqpilot_ai.report.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse.Criterion;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse.Requirement;
import com.reqpilot.reqpilot_ai.agent.analyst.BusinessAnalystResponse.Story;
import com.reqpilot.reqpilot_ai.agent.discovery.ContextDiscoveryResponse;
import com.reqpilot.reqpilot_ai.agent.discovery.ContextDiscoveryResponse.AssumptionItem;
import com.reqpilot.reqpilot_ai.agent.discovery.ContextDiscoveryResponse.Fact;
import com.reqpilot.reqpilot_ai.agent.discovery.ContextDiscoveryResponse.Gap;
import com.reqpilot.reqpilot_ai.agent.discovery.ContextDiscoveryResponse.Question;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaResponse.Scenario;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewResponse;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.MarkdownReportRenderer;
import com.reqpilot.reqpilot_ai.requirement.demo.DemoDatasetLoader;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGateway;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The analyses API end to end: real schema and demo dataset in PostgreSQL, the four real agents,
 * mocked LLM answers, stored runs and reports. No external AI calls.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class AnalysisApiIntegrationTest {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private DemoDatasetLoader loader;

	@MockitoBean
	private LlmGateway llmGateway;

	@Autowired
	private JdbcClient jdbc;

	@Autowired
	private JsonMapper json;

	@BeforeEach
	void loadDemoData() {
		loader.load();
	}

	@Test
	void returnsAReportWithTheStatusDecidedByTheQualityGate() throws Exception {
		AtomicBoolean transactionDuringLlmCall = new AtomicBoolean();
		AtomicReference<String> storedStatusDuringLlmCall = new AtomicReference<>();
		given(llmGateway.generateStructured(any(), eq(ContextDiscoveryResponse.class))).willAnswer(invocation -> {
			transactionDuringLlmCall.compareAndSet(false, TransactionSynchronizationManager.isActualTransactionActive());
			// the run was committed before the first LLM call (read in a new connection)
			storedStatusDuringLlmCall.set(jdbc.sql("SELECT execution_status FROM analysis_runs WHERE id = :id")
				.param("id", UUID.fromString(MDC.get("analysisId")))
				.query(String.class)
				.single());
			return contextDiscoveryAnswer();
		});
		given(llmGateway.generateStructured(any(), eq(BusinessAnalystResponse.class)))
			.willReturn(businessAnalystAnswer());
		given(llmGateway.generateStructured(any(), eq(TechnicalQaResponse.class))).willReturn(technicalQaAnswer());
		given(llmGateway.generateStructured(any(), eq(QualityReviewResponse.class))).willReturn(qualityReviewAnswer());

		MvcResult result = mvc
			.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
				.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isCreated())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			// QI-001 is a MAJOR artifact defect: revision required; blocked AC-002 is listed as well
			.andExpect(jsonPath("$.executionStatus").value("COMPLETED"))
			.andExpect(jsonPath("$.status").value("REVISION_REQUIRED"))
			.andExpect(jsonPath("$.statusNote", startsWith("The report has correctable")))
			.andExpect(jsonPath("$.qualityGate.issues[*].code", hasItem("BLOCKED_CRITERION")))
			.andExpect(jsonPath("$.qualityGate.issues[*].code", hasItem("REVIEW_ARTIFACT_DEFECT")))
			.andExpect(jsonPath("$.qualityGate.unresolvedQuestions[*].id", hasItem("Q-1")))
			.andExpect(jsonPath("$.traceability.metrics.acceptanceCriteria").value(2))
			.andExpect(jsonPath("$.traceability.rows[*].acceptanceCriterionId", contains("AC-001", "AC-002")))
			.andExpect(jsonPath("$.request.projectId").value("ECOMMERCE"))
			.andExpect(jsonPath("$.stages[*].stage", contains("CONTEXT_DISCOVERY", "BUSINESS_ANALYSIS",
					"TECHNICAL_QA", "QUALITY_REVIEW")))
			.andExpect(jsonPath("$.stages[*].promptVersion", contains("context-discovery/v2",
					"business-analyst/v2", "technical-qa/v2", "quality-reviewer/v1")))
			// the review refers to the unchanged generated ids
			.andExpect(jsonPath("$.qualityReview.status").value("COMPLETED"))
			.andExpect(jsonPath("$.qualityReview.issues[0].id").value("QI-001"))
			.andExpect(jsonPath("$.qualityReview.issues[0].affectedArtifactIds", contains("AC-001")))
			.andExpect(jsonPath("$.qualityReview.issues[0].supportingSources[0].sourceId").value("US-LOY-01"))
			.andExpect(jsonPath("$.qualityReview.issues[0].supportingSources[0].type").value("USER_STORY"))
			.andExpect(jsonPath("$.qualityReview.summary.major").value(1))
			.andExpect(jsonPath("$.generatedRequirements.acceptanceCriteria[*].id", contains("AC-001", "AC-002")))
			// existing requirements come from PostgreSQL (demo dataset)
			.andExpect(jsonPath("$.sourceContext.project.featureAreaName").exists())
			.andExpect(jsonPath("$.sourceContext.existingRequirements[*].id", hasItem("US-LOY-03")))
			.andExpect(jsonPath("$.sourceContext.confirmedFacts[0].sources[0].excerpt")
				.value("Guests cannot join without creating an account"))
			.andExpect(jsonPath("$.generatedRequirements.userStories[0].text")
				.value("As a guest, I want to be told that I need an account, so that I understand how to join."))
			.andExpect(jsonPath("$.generatedRequirements.acceptanceCriteria[0].testScenarioIds", contains("TC-001", "TC-002")))
			.andExpect(jsonPath("$.generatedRequirements.acceptanceCriteria[1].blockingQuestionIds", contains("Q-1")))
			.andExpect(jsonPath("$.testSpecification.testScenarios[2].pending").value(true))
			.andExpect(jsonPath("$.testSpecification.testScenarios[2].pendingQuestionIds", contains("Q-1")))
			.andExpect(jsonPath("$.openItems.clarificationQuestions[0].id").value("Q-1"))
			.andExpect(jsonPath("$.openItems.blockedCriteria[0].acceptanceCriterionId").value("AC-002"))
			.andExpect(jsonPath("$.coverage.coveredByScenarios").value(1))
			.andExpect(jsonPath("$.coverage.blocked").value(1))
			.andExpect(jsonPath("$.coverage.uncoveredCriterionIds", hasSize(0)))
			.andExpect(jsonPath("$.sourceContext.additionalSources", hasSize(0)))
			.andReturn();

		String analysisId = result.getResponse().getHeader(AnalysisController.ANALYSIS_ID_HEADER);
		assertThat(analysisId).isNotBlank();
		assertThat(result.getResponse().getContentAsString()).contains("\"analysisId\":\"" + analysisId + "\"");
		assertThat(transactionDuringLlmCall).isFalse();
		assertThat(storedStatusDuringLlmCall).hasValue("RUNNING");
		assertThat(result.getResponse().getHeader("Location")).isEqualTo("/api/v1/analyses/" + analysisId);
	}

	@Test
	void storesTheRunAndServesTheSameReportAsJsonAndMarkdown() throws Exception {
		stubSuccessfulAgents();
		String posted = mvc
			.perform(post("/api/v1/analyses?detail=full").contentType(MediaType.APPLICATION_JSON)
				.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isCreated())
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		String id = json.readTree(posted).get("analysisId").asString();

		mvc.perform(get("/api/v1/analyses/{id}", id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.analysisId").value(id))
			.andExpect(jsonPath("$.projectId").value("ECOMMERCE"))
			.andExpect(jsonPath("$.featureArea").value("LOYALTY"))
			.andExpect(jsonPath("$.featureBrief", startsWith("Customers should be able")))
			.andExpect(jsonPath("$.executionStatus").value("COMPLETED"))
			.andExpect(jsonPath("$.reportStatus").value("REVISION_REQUIRED"))
			.andExpect(jsonPath("$.promptVersions", contains("context-discovery/v2", "business-analyst/v2",
					"technical-qa/v2", "quality-reviewer/v1")))
			.andExpect(jsonPath("$.stages", hasSize(4)))
			.andExpect(jsonPath("$.stages[0].usage.chatCalls").value(0))
			.andExpect(jsonPath("$.failure").doesNotExist())
			.andExpect(jsonPath("$.durationMs").isNumber())
			.andExpect(jsonPath("$.completedAt").exists());
		String stored = mvc.perform(get("/api/v1/analyses/{id}/report?detail=full", id))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		assertThat(json.readTree(stored)).isEqualTo(json.readTree(posted));
		mvc.perform(get("/api/v1/analyses/{id}/report", id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.sourceContext.existingRequirements[*].id",
					containsInAnyOrder("US-LOY-01", "US-LOY-03", "US-PAY-01-AC1")));

		String markdown = mvc.perform(get("/api/v1/analyses/{id}/report/markdown?detail=full", id))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith("text/markdown"))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);
		EngineeringReport report = json.readValue(stored, EngineeringReport.class);
		assertThat(markdown).isEqualTo(MarkdownReportRenderer.render(report))
			.contains("`" + id + "`", "[TC-003](#tc-003)", "<a id=\"tc-003\"></a>TC-003 | [AC-002](#ac-002)");
	}

	@Test
	void storesAFailedRunWithItsCompletedStagesAndNoReport() throws Exception {
		given(llmGateway.generateStructured(any(), eq(ContextDiscoveryResponse.class)))
			.willReturn(contextDiscoveryAnswer());
		given(llmGateway.generateStructured(any(), eq(BusinessAnalystResponse.class)))
			.willReturn(new BusinessAnalystResponse(null, List.of(), List.of(), List.of(), null, null));
		String id = mvc
			.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
				.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isBadGateway())
			.andReturn()
			.getResponse()
			.getHeader(AnalysisController.ANALYSIS_ID_HEADER);

		mvc.perform(get("/api/v1/analyses/{id}", id))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.executionStatus").value("FAILED"))
			.andExpect(jsonPath("$.reportStatus").doesNotExist())
			.andExpect(jsonPath("$.stages[*].stage", contains("CONTEXT_DISCOVERY")))
			.andExpect(jsonPath("$.promptVersions", contains("context-discovery/v2")))
			.andExpect(jsonPath("$.failure.failedStage").value("BUSINESS_ANALYSIS"))
			.andExpect(jsonPath("$.failure.type").value("AI_OUTPUT_REJECTED"))
			.andExpect(jsonPath("$.failure.violations", hasItem("businessRequirements is missing")));
		mvc.perform(get("/api/v1/analyses/{id}/report", id))
			.andExpect(status().isConflict())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.executionStatus").value("FAILED"));
		mvc.perform(get("/api/v1/analyses/{id}/report/markdown", id)).andExpect(status().isConflict());
	}

	@ParameterizedTest
	@CsvSource({ "AUTHENTICATION, 502, false", "AUTHORIZATION, 502, false", "RATE_LIMITED, 503, true",
			"UNAVAILABLE, 503, true", "TIMEOUT, 504, true", "INVALID_RESPONSE, 502, false" })
	void translatesAFailedAiCallAndStoresTheFailedStage(LlmGatewayException.Reason reason, int status,
			boolean retryable) throws Exception {
		given(llmGateway.generateStructured(any(), eq(ContextDiscoveryResponse.class)))
			.willReturn(contextDiscoveryAnswer());
		given(llmGateway.generateStructured(any(), eq(BusinessAnalystResponse.class)))
			.willThrow(new LlmGatewayException(reason, "LLM chat request to deployment secret-deployment failed"));

		String id = mvc
			.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
				.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().is(status))
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.aiFailure").value(reason.name()))
			.andExpect(jsonPath("$.retryable").value(retryable))
			.andExpect(jsonPath("$.failedStage").value("BUSINESS_ANALYSIS"))
			.andExpect(jsonPath("$.detail", not(containsString("secret"))))
			.andReturn()
			.getResponse()
			.getHeader(AnalysisController.ANALYSIS_ID_HEADER);

		mvc.perform(get("/api/v1/analyses/{id}", id))
			.andExpect(jsonPath("$.executionStatus").value("FAILED"))
			.andExpect(jsonPath("$.failure.failedStage").value("BUSINESS_ANALYSIS"))
			.andExpect(jsonPath("$.failure.type")
				.value(reason == LlmGatewayException.Reason.INVALID_RESPONSE ? "AI_OUTPUT_UNREADABLE" : "AI_CALL_FAILED"))
			.andExpect(jsonPath("$.failure.message", not(containsString("secret"))))
			.andExpect(jsonPath("$.stages[*].stage", contains("CONTEXT_DISCOVERY")));
	}

	@Test
	void answersServiceUnavailableWhenNoAiServiceIsConfigured() throws Exception {
		// what the fallback gateway of the standard test profile throws (UnavailableLlmGatewayConfigurationTest)
		given(llmGateway.generateStructured(any(), any())).willThrow(new LlmGatewayException(
				LlmGatewayException.Reason.NOT_CONFIGURED, "No LLM gateway for the configured chat model"));

		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
			.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isServiceUnavailable())
			.andExpect(jsonPath("$.title").value("AI service not configured"))
			.andExpect(jsonPath("$.aiFailure").value("NOT_CONFIGURED"));
	}

	@Test
	void rejectsANulCharacterBeforeStoringAnything() throws Exception {
		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
			.content("{\"projectId\": \"ECOMMERCE\", \"featureArea\": \"LOYALTY\", \"featureBrief\": \"Points\\u0000\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.errors[0].field").value("featureBrief"));
		verifyNoInteractions(llmGateway);
	}

	@Test
	void storesARunForAnUnknownProjectAsFailed() throws Exception {
		String id = mvc
			.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
				.content("{\"projectId\": \"UNKNOWN\", \"featureArea\": \"LOYALTY\", \"featureBrief\": \"Points.\"}"))
			.andExpect(status().isNotFound())
			.andReturn()
			.getResponse()
			.getHeader(AnalysisController.ANALYSIS_ID_HEADER);

		mvc.perform(get("/api/v1/analyses/{id}", id))
			.andExpect(jsonPath("$.executionStatus").value("FAILED"))
			.andExpect(jsonPath("$.failure.type").value("PROJECT_NOT_FOUND"))
			.andExpect(jsonPath("$.failure.failedStage").value("CONTEXT_DISCOVERY"))
			.andExpect(jsonPath("$.stages", hasSize(0)));
	}

	@Test
	void answersNotFoundForAnUnknownAnalysisAndBadRequestForAnInvalidId() throws Exception {
		UUID unknown = UUID.randomUUID();
		for (String path : List.of("/api/v1/analyses/{id}", "/api/v1/analyses/{id}/report",
				"/api/v1/analyses/{id}/report/markdown")) {
			mvc.perform(get(path, unknown))
				.andExpect(status().isNotFound())
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.title").value("Analysis not found"));
		}
		mvc.perform(get("/api/v1/analyses/{id}", "not-a-uuid")).andExpect(status().isBadRequest());
		verifyNoInteractions(llmGateway);
	}

	@Test
	void listsOnlyCitedSourcesByDefaultAndAllWithDetailFull() throws Exception {
		stubSuccessfulAgents();

		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
			.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isCreated())
			// cited by the fact, the gap and the assumption of the stubbed context discovery
			.andExpect(jsonPath("$.sourceContext.existingRequirements[*].id",
					containsInAnyOrder("US-LOY-01", "US-LOY-03", "US-PAY-01-AC1")))
			.andExpect(jsonPath("$.sourceContext.sourcesGivenToAgents", greaterThan(3)));
		mvc.perform(post("/api/v1/analyses?detail=FULL").contentType(MediaType.APPLICATION_JSON)
			.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isCreated())
			.andExpect(jsonPath("$.sourceContext.existingRequirements", hasSize(greaterThan(3))));
	}

	@Test
	void rendersTheReportAsMarkdownOnRequest() throws Exception {
		stubSuccessfulAgents();

		String markdown = mvc
			.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
				.accept("text/markdown")
				.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isCreated())
			.andExpect(content().contentTypeCompatibleWith("text/markdown"))
			.andExpect(header().exists(AnalysisController.ANALYSIS_ID_HEADER))
			.andReturn()
			.getResponse()
			.getContentAsString(StandardCharsets.UTF_8);

		assertThat(markdown).startsWith("# Engineering report: ECOMMERCE / LOYALTY")
			.contains("**Status: REVISION_REQUIRED**", "## Acceptance Criteria", "<a id=\"ac-002\"></a>AC-002",
					"**blocked** by [Q-1](#q-1)", "## Clarification Questions", "**Q-1** How many points");
	}

	@Test
	void answersErrorsAsProblemJsonAlsoWhenMarkdownIsRequested() throws Exception {
		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
			.accept("text/markdown")
			.content("{\"projectId\": \"UNKNOWN\", \"featureArea\": \"LOYALTY\", \"featureBrief\": \"Points.\"}"))
			.andExpect(status().isNotFound())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
		mvc.perform(post("/api/v1/analyses?detail=everything").contentType(MediaType.APPLICATION_JSON)
			.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isBadRequest())
			.andExpect(jsonPath("$.detail").value("detail must be one of summary, full"));
		verifyNoInteractions(llmGateway);
	}

	@Test
	void returnsTheReportWithoutReviewWhenTheReviewIsRejected() throws Exception {
		stubSuccessfulAgents();
		given(llmGateway.generateStructured(any(), eq(QualityReviewResponse.class)))
			.willReturn(new QualityReviewResponse(List.of(new QualityReviewResponse.Issue("QI-001", "CONSISTENCY",
					"MAJOR", "ARTIFACT_DEFECT", List.of("SCOPE-1"), List.of(), List.of(), "Conflict.", "Fix it.")),
					List.of()));

		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
			.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isCreated())
			// no semantic review: no artifact defect, but not ready for review either
			.andExpect(jsonPath("$.status").value("NEEDS_CLARIFICATION"))
			.andExpect(jsonPath("$.qualityGate.issues[*].category", hasItem("REVIEW_MISSING")))
			.andExpect(jsonPath("$.qualityGate.issues[*].code", hasItem("REVIEW_UNAVAILABLE")))
			.andExpect(jsonPath("$.stages[*].stage", contains("CONTEXT_DISCOVERY", "BUSINESS_ANALYSIS",
					"TECHNICAL_QA")))
			.andExpect(jsonPath("$.qualityReview.status").value("UNAVAILABLE"))
			.andExpect(jsonPath("$.qualityReview.violations",
					contains("issues[0].affectedArtifactIds[0] is not a known id")))
			.andExpect(jsonPath("$.generatedRequirements.acceptanceCriteria[*].id", contains("AC-001", "AC-002")))
			.andExpect(jsonPath("$.testSpecification.testScenarios", hasSize(3)));
	}

	private void stubSuccessfulAgents() {
		given(llmGateway.generateStructured(any(), eq(ContextDiscoveryResponse.class)))
			.willReturn(contextDiscoveryAnswer());
		given(llmGateway.generateStructured(any(), eq(BusinessAnalystResponse.class)))
			.willReturn(businessAnalystAnswer());
		given(llmGateway.generateStructured(any(), eq(TechnicalQaResponse.class))).willReturn(technicalQaAnswer());
		given(llmGateway.generateStructured(any(), eq(QualityReviewResponse.class))).willReturn(qualityReviewAnswer());
	}

	@Test
	void rejectsAnInvalidRequestWithoutCallingAnAgent() throws Exception {
		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
			.content("{\"projectId\": \"ecommerce\", \"featureArea\": \"LOYALTY\", \"featureBrief\": \" \"}"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.title").value("Invalid request"))
			.andExpect(jsonPath("$.errors[*].field", hasItem("projectId")))
			.andExpect(jsonPath("$.errors[*].field", hasItem("featureBrief")))
			.andExpect(jsonPath("$.errors", hasSize(2)));
		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON).content("{\"projectId\": "))
			.andExpect(status().isBadRequest());
		// a brief of Unicode spaces only (U+3000) is blank too
		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
			.content("{\"projectId\": \"ECOMMERCE\", \"featureArea\": \"LOYALTY\", \"featureBrief\": \"\u3000\"}"))
			.andExpect(status().isBadRequest())
			.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
			.andExpect(jsonPath("$.errors[*].field", contains("featureBrief")));
		verifyNoInteractions(llmGateway);
	}

	@Test
	void answersNotFoundForAnUnknownProject(CapturedOutput output) throws Exception {
		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
			.content("{\"projectId\": \"UNKNOWN\", \"featureArea\": \"LOYALTY\", \"featureBrief\": \"Points.\"}"))
			.andExpect(status().isNotFound())
			.andExpect(header().exists(AnalysisController.ANALYSIS_ID_HEADER))
			.andExpect(jsonPath("$.executionStatus").value("FAILED"))
			.andExpect(jsonPath("$.failedStage").value("CONTEXT_DISCOVERY"))
			.andExpect(jsonPath("$.completedStages", hasSize(0)));
		verifyNoInteractions(llmGateway);
		assertThat(output).contains("Stage CONTEXT_DISCOVERY (context-discovery) failed after")
			.contains("RequirementNotFoundException: Project UNKNOWN does not exist")
			.contains("runs with the 'demo' profile")
			.contains("answered HTTP 404 (Project or feature area not found)");
	}

	@Test
	void stopsAfterARejectedAgentOutputAndReportsTheFailedStage() throws Exception {
		given(llmGateway.generateStructured(any(), eq(ContextDiscoveryResponse.class)))
			.willReturn(contextDiscoveryAnswer());
		given(llmGateway.generateStructured(any(), eq(BusinessAnalystResponse.class)))
			.willReturn(new BusinessAnalystResponse(null, List.of(), List.of(), List.of(), null, null));

		mvc.perform(post("/api/v1/analyses").contentType(MediaType.APPLICATION_JSON)
			.content(AnalysisController.DEMO_REQUEST))
			.andExpect(status().isBadGateway())
			.andExpect(jsonPath("$.title").value("AI output rejected"))
			.andExpect(jsonPath("$.executionStatus").value("FAILED"))
			.andExpect(jsonPath("$.failedStage").value("BUSINESS_ANALYSIS"))
			.andExpect(jsonPath("$.completedStages[*].stage", contains("CONTEXT_DISCOVERY")))
			.andExpect(jsonPath("$.violations", hasItem("businessRequirements is missing")))
			.andExpect(jsonPath("$.analysisId").exists());
		verify(llmGateway, never()).generateStructured(any(), eq(TechnicalQaResponse.class));
	}

	@Test
	void documentsTheEndpointWithAnExampleRequest() throws Exception {
		mvc.perform(get("/v3/api-docs"))
			.andExpect(status().isOk())
			.andExpect(jsonPath("$.info.title").value("ReqPilot AI API"))
			.andExpect(jsonPath("$.paths['/api/v1/analyses'].post.summary").exists())
			.andExpect(jsonPath("$.paths['/api/v1/analyses/{analysisId}'].get.summary").exists())
			.andExpect(jsonPath("$.paths['/api/v1/analyses/{analysisId}/report'].get.summary").exists())
			.andExpect(jsonPath("$.paths['/api/v1/analyses/{analysisId}/report/markdown'].get.summary").exists())
			.andExpect(content().string(containsString("Loyalty programme (demo dataset)")));
		mvc.perform(get("/swagger-ui/index.html")).andExpect(status().isOk());
	}

	@Test
	void servesTheDemoPage() throws Exception {
		mvc.perform(get("/index.html"))
			.andExpect(status().isOk())
			.andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
			.andExpect(content().string(containsString("fetch('/api/v1/analyses'")));
	}

	private static ContextDiscoveryResponse contextDiscoveryAnswer() {
		return new ContextDiscoveryResponse(
				List.of(new Fact("Only registered customers can join the loyalty programme.", List.of("US-LOY-01"),
						"Guests cannot join without creating an account")),
				List.of(new Gap("The points earning rate is not defined.", List.of("US-LOY-03"))),
				List.of(new AssumptionItem("Points are credited after payment.", "The order is final then.",
						List.of("US-PAY-01-AC1"))),
				List.of(new Question("How many points does a member earn per currency unit spent?",
						"US-LOY-03 records the earning rate as open.", List.of("US-LOY-03"))));
	}

	private static BusinessAnalystResponse businessAnalystAnswer() {
		return new BusinessAnalystResponse(
				List.of(new Requirement("BR-001", "Only registered customers can be loyalty members.", "SOURCE_GROUNDED",
						List.of("F-1"), List.of(), List.of(), List.of()),
						new Requirement("BR-002", "Members collect points for paid orders.", "PROPOSED", List.of(),
								List.of("US-LOY-03"), List.of("A-1"), List.of("Q-1"))),
				List.of(new Story("US-001", "BR-001", "a guest", "to be told that I need an account",
						"I understand how to join", "SOURCE_GROUNDED", List.of("F-1"), List.of(), List.of(), List.of()),
						new Story("US-002", "BR-002", "a member", "to collect points for my purchases", "I am rewarded",
								"PROPOSED", List.of(), List.of(), List.of("A-1"), List.of("Q-1"))),
				List.of(new Criterion("AC-001", "US-001", "a guest", "they choose to join the programme",
						"they are asked to create an account", "SOURCE_GROUNDED", List.of("F-1"), List.of(), List.of(),
						List.of()),
						new Criterion("AC-002", "US-002", "a member with a paid order", "the payment is confirmed",
								"points are credited at the rate decided by the business", "PROPOSED", List.of(),
								List.of(), List.of("A-1"), List.of("Q-1"))),
				List.of(), null, null);
	}

	private static TechnicalQaResponse technicalQaAnswer() {
		return new TechnicalQaResponse(
				List.of(new Scenario("TC-001", "AC-001", "HAPPY_PATH", "Guest is asked to register", "a guest",
						"they choose to join", "they are asked to create an account", List.of()),
						new Scenario("TC-002", "AC-001", "SECURITY", "Guest cannot join through the API",
								"a guest without a session", "they call the join operation directly",
								"the request is rejected", List.of()),
						new Scenario("TC-003", "AC-002", "HAPPY_PATH", "Points after payment",
								"a member with a paid order", "the payment is confirmed",
								"points are credited; the amount is pending Q-1", List.of("Q-1"))),
				List.of(), List.of(), List.of(), List.of());
	}

	private static QualityReviewResponse qualityReviewAnswer() {
		return new QualityReviewResponse(List.of(new QualityReviewResponse.Issue("QI-001", "AMBIGUITY", "MAJOR",
				"ARTIFACT_DEFECT", List.of("AC-001"), List.of("US-LOY-01"), List.of(),
				"\"Asked to create an account\" does not say where the guest is sent.",
				"Name the page or message the guest sees.")), List.of());
	}

}
