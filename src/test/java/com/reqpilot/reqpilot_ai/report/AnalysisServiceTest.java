package com.reqpilot.reqpilot_ai.report;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.AgentOutputValidationException;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewFixtures;
import com.reqpilot.reqpilot_ai.analysis.AnalysisFailedException;
import com.reqpilot.reqpilot_ai.analysis.AnalysisMetrics;
import com.reqpilot.reqpilot_ai.analysis.AnalysisOrchestrator;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.analysis.ReviewOutcome;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import com.reqpilot.reqpilot_ai.report.persistence.AnalysisRunRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import org.springframework.dao.DataIntegrityViolationException;

class AnalysisServiceTest {

	private static final AnalysisRequest REQUEST = new AnalysisRequest("ECOMMERCE", "LOYALTY", "Points.");

	private static final StageExecution DISCOVERY = new StageExecution(AnalysisStage.CONTEXT_DISCOVERY,
			"context-discovery", "context-discovery/v2", 10);

	private final AnalysisOrchestrator orchestrator = mock(AnalysisOrchestrator.class);

	private final AnalysisRunRepository runs = mock(AnalysisRunRepository.class);

	private final SimpleMeterRegistry meters = new SimpleMeterRegistry();

	private final AnalysisService service = new AnalysisService(orchestrator, new EngineeringReportAssembler(), runs,
			new AnalysisMetrics(meters));

	@Test
	void storesTheRunBeforeTheAgentsAndTheReportWithTheCompletedState() {
		given(orchestrator.analyse(any(UUID.class), eq(REQUEST))).willAnswer(invocation -> result(invocation.getArgument(0)));

		EngineeringReport report = service.analyse(REQUEST);

		InOrder order = inOrder(runs, orchestrator);
		ArgumentCaptor<UUID> id = ArgumentCaptor.forClass(UUID.class);
		order.verify(runs).insertPending(id.capture(), eq(REQUEST), any(Instant.class));
		order.verify(runs).markRunning(eq(id.getValue()), any(Instant.class));
		order.verify(orchestrator).analyse(id.getValue(), REQUEST);
		order.verify(runs).markCompleted(eq(id.getValue()), eq(report), eq(List.of(DISCOVERY)), any(Instant.class),
				anyLong());
		verify(runs, never()).markFailed(any(), any(), any(), any(), anyLong());
		assertThat(report.analysisId()).isEqualTo(id.getValue());
		// the stored, returned report is the complete one
		assertThat(report.withDetail(ReportDetail.FULL)).isSameAs(report);
		assertThat(meters.get(AnalysisMetrics.WORKFLOW)
			.tag("outcome", "COMPLETED")
			.tag("report.status", report.status().name())
			.tag("failure", "none")
			.timer()
			.count()).isEqualTo(1);
	}

	@Test
	void storesADatabaseFailureAfterTheAgentsWithoutRowDataAndKeepsTheAnalysisId() {
		given(orchestrator.analyse(any(UUID.class), eq(REQUEST))).willAnswer(invocation -> result(invocation.getArgument(0)));
		willThrow(new DataIntegrityViolationException("Failing row contains (confidential brief)",
				new SQLException("Failing row contains (confidential brief)", "23514")))
			.given(runs)
			.markCompleted(any(), any(), any(), any(), anyLong());
		given(runs.markFailed(any(), any(), any(), any(), anyLong())).willReturn(true);

		ArgumentCaptor<UUID> id = ArgumentCaptor.forClass(UUID.class);
		assertThatThrownBy(() -> service.analyse(REQUEST))
			.isInstanceOfSatisfying(AnalysisStorageException.class, ex -> {
				verify(runs).insertPending(id.capture(), any(), any());
				assertThat(ex.getAnalysisId()).isEqualTo(id.getValue());
			})
			.hasNoCause()
			.hasMessageNotContaining("confidential");

		ArgumentCaptor<AnalysisFailure> failure = ArgumentCaptor.forClass(AnalysisFailure.class);
		verify(runs).markFailed(eq(id.getValue()), eq(List.of(DISCOVERY)), failure.capture(), any(Instant.class),
				anyLong());
		assertThat(failure.getValue().type()).isEqualTo(AnalysisFailure.Type.DATABASE_ERROR);
		assertThat(failure.getValue().message()).contains("SQLState 23514").doesNotContain("confidential");
		assertThat(meters.get(AnalysisMetrics.WORKFLOW).tag("outcome", "FAILED").tag("failure", "DATABASE_ERROR")
			.timer()
			.count()).isEqualTo(1);
	}

	@Test
	void storesAFailureWhenTheRunCannotBeStartedSoItNeverStaysPending() {
		willThrow(new IllegalStateException("transition impossible")).given(runs).markRunning(any(), any());

		assertThatThrownBy(() -> service.analyse(REQUEST)).isInstanceOf(IllegalStateException.class);

		verify(runs).markFailed(any(UUID.class), eq(List.of()), any(AnalysisFailure.class), any(Instant.class),
				anyLong());
		verify(orchestrator, never()).analyse(any(UUID.class), any());
	}

	@Test
	void storesAFailureAlsoForAnError() {
		var error = new StackOverflowError();
		given(orchestrator.analyse(any(UUID.class), eq(REQUEST))).willThrow(error);

		assertThatThrownBy(() -> service.analyse(REQUEST)).isSameAs(error);

		ArgumentCaptor<AnalysisFailure> failure = ArgumentCaptor.forClass(AnalysisFailure.class);
		verify(runs).markFailed(any(UUID.class), eq(List.of()), failure.capture(), any(Instant.class), anyLong());
		assertThat(failure.getValue().type()).isEqualTo(AnalysisFailure.Type.UNEXPECTED_ERROR);
	}

	@Test
	void marksUnfinishedRunsAsInterrupted() {
		given(runs.failUnfinished(any(), any(), any())).willReturn(2);
		Instant processStart = Instant.parse("2026-12-15T10:00:00Z");

		assertThat(service.failInterruptedRuns(processStart)).isEqualTo(2);

		verify(runs).failUnfinished(eq(AnalysisFailure.interrupted()), eq(processStart), any(Instant.class));
	}

	@Test
	void runsNoAgentWhenTheRunCannotBeStored() {
		willThrow(new IllegalStateException("database down")).given(runs).insertPending(any(), any(), any());

		assertThatThrownBy(() -> service.analyse(REQUEST)).isInstanceOf(IllegalStateException.class);

		verify(orchestrator, never()).analyse(any(UUID.class), any());
	}

	@Test
	void storesAFailedStageWithItsCompletedStagesAndSanitizedFailure() {
		var rejected = new AgentOutputValidationException("business-analyst", List.of("businessRequirements is missing"));
		given(orchestrator.analyse(any(UUID.class), eq(REQUEST))).willAnswer(invocation -> {
			throw new AnalysisFailedException(invocation.getArgument(0), AnalysisStage.BUSINESS_ANALYSIS,
					List.of(DISCOVERY), rejected);
		});
		given(runs.markFailed(any(), any(), any(), any(), anyLong())).willReturn(true);

		assertThatThrownBy(() -> service.analyse(REQUEST)).isInstanceOf(AnalysisFailedException.class)
			.hasCause(rejected);

		ArgumentCaptor<AnalysisFailure> failure = ArgumentCaptor.forClass(AnalysisFailure.class);
		verify(runs).markFailed(any(UUID.class), eq(List.of(DISCOVERY)), failure.capture(), any(Instant.class),
				anyLong());
		assertThat(failure.getValue()).isEqualTo(new AnalysisFailure(AnalysisStage.BUSINESS_ANALYSIS,
				AnalysisFailure.Type.AI_OUTPUT_REJECTED, "The output of business-analyst failed validation.",
				List.of("businessRequirements is missing")));
		verify(runs, never()).markCompleted(any(), any(), any(), any(), anyLong());
	}

	@Test
	void storesAFailureAfterTheAgentsWhenTheReportCannotBeStored() {
		given(orchestrator.analyse(any(UUID.class), eq(REQUEST))).willAnswer(invocation -> result(invocation.getArgument(0)));
		willThrow(new IllegalStateException("constraint violated")).given(runs)
			.markCompleted(any(), any(), any(), any(), anyLong());

		assertThatThrownBy(() -> service.analyse(REQUEST)).isInstanceOf(IllegalStateException.class);

		ArgumentCaptor<AnalysisFailure> failure = ArgumentCaptor.forClass(AnalysisFailure.class);
		verify(runs).markFailed(any(UUID.class), eq(List.of(DISCOVERY)), failure.capture(), any(Instant.class),
				anyLong());
		assertThat(failure.getValue().type()).isEqualTo(AnalysisFailure.Type.UNEXPECTED_ERROR);
		assertThat(failure.getValue().failedStage()).isNull();
		assertThat(failure.getValue().message()).doesNotContain("constraint violated");
	}

	@Test
	void neverHidesTheOriginalFailureWhenStoringItFails() {
		var cause = new IllegalArgumentException("bug");
		given(orchestrator.analyse(any(UUID.class), eq(REQUEST))).willThrow(cause);
		willThrow(new IllegalStateException("database down")).given(runs)
			.markFailed(any(), any(), any(), any(), anyLong());

		assertThatThrownBy(() -> service.analyse(REQUEST)).isSameAs(cause);
	}

	@Test
	void servesTheStoredReportAtTheRequestedDetail() {
		UUID id = UUID.randomUUID();
		EngineeringReport stored = new EngineeringReportAssembler().assemble(result(id));
		given(runs.findReport(id)).willReturn(Optional.of(stored));

		assertThat(service.report(id, ReportDetail.FULL)).isSameAs(stored);
		assertThat(service.report(id, ReportDetail.SUMMARY)).isEqualTo(stored.withDetail(ReportDetail.SUMMARY));
	}

	@Test
	void distinguishesUnknownAnalysesFromRunsWithoutReport() {
		UUID unknown = UUID.randomUUID();
		UUID failed = UUID.randomUUID();
		given(runs.findReport(any())).willReturn(Optional.empty());
		given(runs.findRun(unknown)).willReturn(Optional.empty());
		given(runs.findRun(failed)).willReturn(Optional.of(new AnalysisRun(failed, "ECOMMERCE", "LOYALTY", "Points.",
				ExecutionStatus.FAILED, null, List.of(), List.of(), List.of(),
				AnalysisFailure.of(AnalysisStage.CONTEXT_DISCOVERY, null), Instant.EPOCH, Instant.EPOCH, Instant.EPOCH,
				0L)));

		assertThatThrownBy(() -> service.report(unknown, ReportDetail.FULL)).isInstanceOf(AnalysisNotFoundException.class);
		assertThatThrownBy(() -> service.run(unknown)).isInstanceOf(AnalysisNotFoundException.class);
		assertThatThrownBy(() -> service.report(failed, ReportDetail.FULL))
			.isInstanceOfSatisfying(ReportNotAvailableException.class,
					ex -> assertThat(ex.getExecutionStatus()).isEqualTo(ExecutionStatus.FAILED));
	}

	private static AnalysisResult result(UUID id) {
		var technical = TechnicalQaFixtures.technicalSpecification();
		return new AnalysisResult(id, Instant.EPOCH, Instant.EPOCH, List.of(DISCOVERY), technical,
				new ReviewOutcome.Completed(QualityReviewFixtures.noIssues(technical)));
	}

}
