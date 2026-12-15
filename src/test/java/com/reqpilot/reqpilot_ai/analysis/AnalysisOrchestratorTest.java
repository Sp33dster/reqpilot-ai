package com.reqpilot.reqpilot_ai.analysis;

import static com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures.CONTEXT;
import static com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures.SPECIFICATION;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import com.reqpilot.reqpilot_ai.agent.Agent;
import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.QualityReview;
import com.reqpilot.reqpilot_ai.agent.RequirementContext;
import com.reqpilot.reqpilot_ai.agent.RequirementSpecification;
import com.reqpilot.reqpilot_ai.agent.TechnicalSpecification;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewFixtures;
import com.reqpilot.reqpilot_ai.requirement.RequirementNotFoundException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmGatewayException;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsage;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsageMeter;
import org.junit.jupiter.api.BeforeEach;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.slf4j.MDC;

import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class AnalysisOrchestratorTest {

	private static final AnalysisRequest REQUEST = CONTEXT.request();

	private final Agent<AnalysisRequest, RequirementContext> contextDiscovery = mockAgent("context-discovery");

	private final Agent<RequirementContext, RequirementSpecification> businessAnalyst = mockAgent("business-analyst");

	private final Agent<RequirementSpecification, TechnicalSpecification> technicalQa = mockAgent("technical-qa");

	private final Agent<TechnicalSpecification, QualityReview> qualityReviewer = mockAgent("quality-reviewer");

	private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

	private final AnalysisOrchestrator orchestrator = new AnalysisOrchestrator(contextDiscovery, businessAnalyst,
			technicalQa, qualityReviewer, new AnalysisMetrics(meters));

	private final TechnicalSpecification technical = TechnicalQaFixtures.technicalSpecification();

	private final QualityReview review = QualityReviewFixtures.review(technical);

	@BeforeEach
	void stubSuccessfulStages() {
		given(contextDiscovery.execute(REQUEST)).willReturn(CONTEXT);
		given(businessAnalyst.execute(CONTEXT)).willReturn(SPECIFICATION);
		given(technicalQa.execute(SPECIFICATION)).willReturn(technical);
		given(qualityReviewer.execute(technical)).willReturn(review);
	}

	@Test
	void runsTheFourStagesInOrderAndHandsOverEachTypedOutput() {
		AnalysisResult result = orchestrator.analyse(REQUEST);

		InOrder order = inOrder(contextDiscovery, businessAnalyst, technicalQa, qualityReviewer);
		order.verify(contextDiscovery).execute(REQUEST);
		order.verify(businessAnalyst).execute(CONTEXT);
		order.verify(technicalQa).execute(SPECIFICATION);
		order.verify(qualityReviewer).execute(technical);
		assertThat(result.qualityReview().completed()).containsSame(review);
		assertThat(result.technicalSpecification()).isSameAs(technical);
		assertThat(result.requirementSpecification()).isSameAs(SPECIFICATION);
		assertThat(result.requirementContext()).isSameAs(CONTEXT);
	}

	@Test
	void recordsTheModelUsageOfEachStageUnderTheGivenId() {
		given(businessAnalyst.execute(CONTEXT)).willAnswer(invocation -> {
			LlmUsageMeter.recordChatCall("claude", 1200, 300, 1500);
			return SPECIFICATION;
		});
		UUID id = UUID.randomUUID();

		AnalysisResult result = orchestrator.analyse(id, REQUEST);

		assertThat(result.analysisId()).isEqualTo(id);
		assertThat(result.stages()).extracting(StageExecution::usage)
			.containsExactly(LlmUsage.NONE, new LlmUsage(1, List.of("claude"), 1200L, 300L, 1500L), LlmUsage.NONE,
					LlmUsage.NONE);
	}

	@Test
	void recordsEveryStageWithAgentPromptVersionAndDuration() {
		AnalysisResult result = orchestrator.analyse(REQUEST);

		assertThat(result.stages()).extracting(StageExecution::stage)
			.containsExactly(AnalysisStage.CONTEXT_DISCOVERY, AnalysisStage.BUSINESS_ANALYSIS,
					AnalysisStage.TECHNICAL_QA, AnalysisStage.QUALITY_REVIEW);
		assertThat(result.stages()).extracting(StageExecution::agent)
			.containsExactly("context-discovery", "business-analyst", "technical-qa", "quality-reviewer");
		assertThat(result.stages()).extracting(StageExecution::promptVersion)
			.containsExactly("context-discovery/v1", "business-analyst/v1", "technical-qa/v1", "quality-reviewer/v1");
		assertThat(result.stages()).allSatisfy(stage -> assertThat(stage.durationMs()).isNotNegative());
		assertThat(result.finishedAt()).isAfterOrEqualTo(result.startedAt());
	}

	@Test
	void stopsAtTheFailingStage() {
		var failure = new AgentOutputValidationException("business-analyst", List.of("userStories is missing"));
		given(businessAnalyst.execute(any())).willThrow(failure);

		assertThatThrownBy(() -> orchestrator.analyse(REQUEST)).isInstanceOf(AnalysisFailedException.class)
			.hasCause(failure)
			.satisfies(ex -> {
				var failed = (AnalysisFailedException) ex;
				assertThat(failed.getFailedStage()).isEqualTo(AnalysisStage.BUSINESS_ANALYSIS);
				assertThat(failed.getCompletedStages()).extracting(StageExecution::stage)
					.containsExactly(AnalysisStage.CONTEXT_DISCOVERY);
				assertThat(failed.getAnalysisId()).isNotNull();
			});
		verify(technicalQa, never()).execute(any());
		verify(qualityReviewer, never()).execute(any());
	}

	@Test
	void returnsTheAnalysisWithoutReviewWhenTheReviewIsRejected(CapturedOutput output) {
		given(qualityReviewer.execute(any())).willThrow(new AgentOutputValidationException("quality-reviewer",
				List.of("issues[0].affectedArtifactIds[0] is not a known id")));

		AnalysisResult result = orchestrator.analyse(REQUEST);

		assertThat(result.technicalSpecification()).isSameAs(technical);
		assertThat(result.qualityReview()).isEqualTo(new ReviewOutcome.Unavailable(
				"Quality Reviewer output rejected (1 violations)",
				List.of("issues[0].affectedArtifactIds[0] is not a known id")));
		assertThat(result.stages()).extracting(StageExecution::stage)
			.containsExactly(AnalysisStage.CONTEXT_DISCOVERY, AnalysisStage.BUSINESS_ANALYSIS,
					AnalysisStage.TECHNICAL_QA);
		assertThat(output).contains("Stage QUALITY_REVIEW (quality-reviewer) failed after")
			.contains("continuing without quality review");
		// no correction loop: every agent ran exactly once
		verify(contextDiscovery).execute(any());
		verify(businessAnalyst).execute(any());
		verify(technicalQa).execute(any());
		verify(qualityReviewer).execute(any());
	}

	@Test
	void returnsTheAnalysisWithoutReviewWhenTheReviewCallFails() {
		given(qualityReviewer.execute(any())).willThrow(new LlmGatewayException("DIAL chat call failed: HTTP 503"));

		AnalysisResult result = orchestrator.analyse(REQUEST);

		assertThat(result.qualityReview()).isEqualTo(
				new ReviewOutcome.Unavailable("Quality Reviewer call failed (LlmGatewayException)", List.of()));
	}

	@Test
	void stillFailsOnAnUnexpectedReviewerError() {
		given(qualityReviewer.execute(any())).willThrow(new IllegalStateException("bug"));

		assertThatThrownBy(() -> orchestrator.analyse(REQUEST)).isInstanceOf(AnalysisFailedException.class)
			.satisfies(ex -> assertThat(((AnalysisFailedException) ex).getFailedStage())
				.isEqualTo(AnalysisStage.QUALITY_REVIEW));
	}

	@Test
	void logsWhichStageFailedAndWhy(CapturedOutput output) {
		given(businessAnalyst.execute(any())).willThrow(new AgentOutputValidationException("business-analyst",
				List.of("userStories is missing", "BR-001 has no user story")));

		assertThatThrownBy(() -> orchestrator.analyse(REQUEST)).isInstanceOf(AnalysisFailedException.class);

		assertThat(output).contains("Stage CONTEXT_DISCOVERY (context-discovery) completed")
			.contains("Stage BUSINESS_ANALYSIS (business-analyst) failed after")
			.contains("2 violations: userStories is missing; BR-001 has no user story");
	}

	@Test
	void runsNoAgentAfterAFailedContextDiscovery() {
		given(contextDiscovery.execute(any())).willThrow(new RequirementNotFoundException("Project X does not exist"));

		assertThatThrownBy(() -> orchestrator.analyse(REQUEST)).isInstanceOf(AnalysisFailedException.class)
			.satisfies(ex -> assertThat(((AnalysisFailedException) ex).getCompletedStages()).isEmpty());
		verify(businessAnalyst, never()).execute(any());
		verify(technicalQa, never()).execute(any());
		verify(qualityReviewer, never()).execute(any());
	}

	@Test
	void usesANewAnalysisIdPerRunAsLoggingCorrelationId() {
		AtomicReference<String> idDuringRun = new AtomicReference<>();
		given(businessAnalyst.execute(CONTEXT)).willAnswer(invocation -> {
			idDuringRun.set(MDC.get(AnalysisOrchestrator.MDC_KEY));
			return SPECIFICATION;
		});

		AnalysisResult first = orchestrator.analyse(REQUEST);
		AnalysisResult second = orchestrator.analyse(REQUEST);

		assertThat(idDuringRun.get()).isEqualTo(second.analysisId().toString());
		assertThat(first.analysisId()).isNotEqualTo(second.analysisId());
		assertThat(MDC.get(AnalysisOrchestrator.MDC_KEY)).isNull();
	}

	@Test
	void putsStageAndAgentIntoTheLoggingContextOnlyWhileTheStageRuns() {
		AtomicReference<String> agentDuringRun = new AtomicReference<>();
		AtomicReference<String> stageDuringRun = new AtomicReference<>();
		given(businessAnalyst.execute(CONTEXT)).willAnswer(invocation -> {
			agentDuringRun.set(MDC.get(AnalysisOrchestrator.MDC_AGENT));
			stageDuringRun.set(MDC.get(AnalysisOrchestrator.MDC_STAGE));
			return SPECIFICATION;
		});

		orchestrator.analyse(REQUEST);

		assertThat(agentDuringRun.get()).isEqualTo("business-analyst");
		assertThat(stageDuringRun.get()).isEqualTo("BUSINESS_ANALYSIS");
		assertThat(MDC.get(AnalysisOrchestrator.MDC_AGENT)).isNull();
		assertThat(MDC.get(AnalysisOrchestrator.MDC_STAGE)).isNull();
	}

	@Test
	void measuresEveryStageAndCountsOnlyReportedTokens() {
		given(businessAnalyst.execute(CONTEXT)).willAnswer(invocation -> {
			LlmUsageMeter.recordChatCall("claude", 1200, 300, 1500);
			return SPECIFICATION;
		});
		given(technicalQa.execute(SPECIFICATION)).willAnswer(invocation -> {
			LlmUsageMeter.recordChatCall("claude", null, null, null);
			return technical;
		});

		orchestrator.analyse(REQUEST);

		assertThat(meters.get(AnalysisMetrics.STAGE).tag("outcome", "success").timers()).hasSize(4);
		assertThat(meters.get(AnalysisMetrics.STAGE).tag("agent", "business-analyst").tag("error", "none").timer().count())
			.isEqualTo(1);
		assertThat(meters.get(AnalysisMetrics.TOKENS).tag("stage", "BUSINESS_ANALYSIS").tag("type", "prompt").counter()
			.count()).isEqualTo(1200);
		assertThat(meters.get(AnalysisMetrics.TOKENS).tag("stage", "BUSINESS_ANALYSIS").tag("type", "completion")
			.counter()
			.count()).isEqualTo(300);
		// unreported usage is counted as an unknown call, never as 0 tokens
		assertThat(meters.find(AnalysisMetrics.TOKENS).tag("stage", "TECHNICAL_QA").counters()).isEmpty();
		assertThat(meters.get(AnalysisMetrics.CALLS).tag("stage", "TECHNICAL_QA").tag("usage", "unknown").counter()
			.count()).isEqualTo(1);
	}

	@Test
	void measuresTheFailedStageWithItsFailureClassAndUsedTokens() {
		given(businessAnalyst.execute(CONTEXT)).willAnswer(invocation -> {
			LlmUsageMeter.recordChatCall("claude", 900, 100, 1000);
			throw new AgentOutputValidationException("business-analyst", List.of("userStories is missing"));
		});

		assertThatThrownBy(() -> orchestrator.analyse(REQUEST)).isInstanceOf(AnalysisFailedException.class);

		assertThat(meters.get(AnalysisMetrics.STAGE)
			.tag("stage", "BUSINESS_ANALYSIS")
			.tag("outcome", "failure")
			.tag("error", "OUTPUT_REJECTED")
			.timer()
			.count()).isEqualTo(1);
		assertThat(meters.get(AnalysisMetrics.TOKENS).tag("stage", "BUSINESS_ANALYSIS").tag("type", "prompt").counter()
			.count()).isEqualTo(900);
	}

	@Test
	void namesTheFailureClassOfAFailedAiCallInLogsAndMetrics(CapturedOutput output) {
		given(contextDiscovery.execute(any())).willThrow(
				new LlmGatewayException(LlmGatewayException.Reason.RATE_LIMITED, "LLM chat request failed (HTTP 429)"));

		assertThatThrownBy(() -> orchestrator.analyse(REQUEST)).isInstanceOf(AnalysisFailedException.class);

		assertThat(output).contains("Stage CONTEXT_DISCOVERY (context-discovery) failed after")
			.contains("[RATE_LIMITED]");
		assertThat(meters.get(AnalysisMetrics.STAGE).tag("stage", "CONTEXT_DISCOVERY").tag("error", "RATE_LIMITED")
			.timer()
			.count()).isEqualTo(1);
	}

	@SuppressWarnings("unchecked")
	private static <I, O> Agent<I, O> mockAgent(String name) {
		Agent<I, O> agent = mock(Agent.class);
		given(agent.name()).willReturn(name);
		return agent;
	}

}
