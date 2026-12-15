package com.reqpilot.reqpilot_ai.report.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.TestcontainersConfiguration;
import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.agent.qa.TechnicalQaFixtures;
import com.reqpilot.reqpilot_ai.agent.review.QualityReviewFixtures;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.analysis.ReviewOutcome;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import com.reqpilot.reqpilot_ai.report.AnalysisFailure;
import com.reqpilot.reqpilot_ai.report.AnalysisRun;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.EngineeringReportAssembler;
import com.reqpilot.reqpilot_ai.shared.llm.LlmUsage;
import org.junit.jupiter.api.Test;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/** {@code analysis_runs} and {@code analysis_reports} against the real Flyway schema. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@ActiveProfiles("test")
class AnalysisRunRepositoryIntegrationTest {

	private static final AnalysisRequest REQUEST = new AnalysisRequest("ECOMMERCE", "LOYALTY",
			"Customers collect points.\nLine two with <tags> and \"quotes\".");

	private static final Instant T0 = Instant.parse("2026-12-15T10:00:00.123456Z");

	private static final List<StageExecution> STAGES = List.of(
			new StageExecution(AnalysisStage.CONTEXT_DISCOVERY, "context-discovery", "context-discovery/v2", 1200,
					new LlmUsage(1, List.of("text-embedding-3-small-1", "claude"), 900L, 300L, 1200L)),
			new StageExecution(AnalysisStage.BUSINESS_ANALYSIS, "business-analyst", "business-analyst/v2", 2300,
					new LlmUsage(1, List.of("claude"), null, null, null)));

	@Autowired
	private AnalysisRunRepository runs;

	@Autowired
	private JdbcClient jdbc;

	@Test
	void storesACompletedRunAndReadsTheReportBackUnchanged() {
		UUID id = UUID.randomUUID();
		EngineeringReport report = report(id);
		runs.insertPending(id, REQUEST, T0);
		assertThat(runs.findRun(id)).hasValueSatisfying(run -> {
			assertThat(run.executionStatus()).isEqualTo(ExecutionStatus.PENDING);
			assertThat(run.startedAt()).isNull();
		});
		runs.markRunning(id, T0.plusSeconds(1));

		runs.markCompleted(id, report, STAGES, T0.plusSeconds(61), 60_000);

		AnalysisRun run = runs.findRun(id).orElseThrow();
		assertThat(run).isEqualTo(new AnalysisRun(id, "ECOMMERCE", "LOYALTY", REQUEST.featureDescription(),
				ExecutionStatus.COMPLETED, report.status(), List.of("text-embedding-3-small-1", "claude"),
				List.of("context-discovery/v2", "business-analyst/v2"), STAGES, null, T0, T0.plusSeconds(1),
				T0.plusSeconds(61), 60_000L));
		// JSONB round trip: equal records, every nested value included
		assertThat(runs.findReport(id)).contains(report);
		assertThat(jdbc.sql("SELECT report_status FROM analysis_reports WHERE analysis_id = :id")
			.param("id", id)
			.query(String.class)
			.single()).isEqualTo(report.status().name());
	}

	@Test
	void storesAFailedRunWithItsSanitizedFailureAndNoReport() {
		UUID id = UUID.randomUUID();
		runs.insertPending(id, REQUEST, T0);
		runs.markRunning(id, T0);
		var failure = new AnalysisFailure(AnalysisStage.TECHNICAL_QA, AnalysisFailure.Type.AI_OUTPUT_REJECTED,
				"The output of technical-qa failed validation.", List.of("testScenarios[0].id is invalid"));

		assertThat(runs.markFailed(id, STAGES, failure, T0.plusSeconds(5), 5_000)).isTrue();

		AnalysisRun run = runs.findRun(id).orElseThrow();
		assertThat(run.executionStatus()).isEqualTo(ExecutionStatus.FAILED);
		assertThat(run.reportStatus()).isNull();
		assertThat(run.failure()).isEqualTo(failure);
		assertThat(run.stages()).isEqualTo(STAGES);
		assertThat(run.durationMs()).isEqualTo(5_000L);
		assertThat(runs.findReport(id)).isEmpty();
		// a finished run stays finished
		assertThat(runs.markFailed(id, List.of(), failure, T0.plusSeconds(9), 9_000)).isFalse();
	}

	@Test
	void storesARunThatFailsBeforeItStarted() {
		UUID id = UUID.randomUUID();
		runs.insertPending(id, REQUEST, T0);

		runs.markFailed(id, List.of(), AnalysisFailure.of(null, new IllegalStateException()), T0, 0);

		assertThat(runs.findRun(id)).hasValueSatisfying(run -> {
			assertThat(run.executionStatus()).isEqualTo(ExecutionStatus.FAILED);
			assertThat(run.startedAt()).isEqualTo(T0);
			assertThat(run.failure().type()).isEqualTo(AnalysisFailure.Type.UNEXPECTED_ERROR);
		});
	}

	@Test
	void completesAtomically_noReportWithoutTheCompletedState() {
		UUID id = UUID.randomUUID();
		runs.insertPending(id, REQUEST, T0);

		// PENDING cannot move to COMPLETED: the whole transaction is rolled back
		assertThatThrownBy(() -> runs.markCompleted(id, report(id), STAGES, T0, 0))
			.isInstanceOf(IllegalStateException.class);

		assertThat(runs.findReport(id)).isEmpty();
		assertThat(runs.findRun(id).orElseThrow().executionStatus()).isEqualTo(ExecutionStatus.PENDING);
		assertThatThrownBy(() -> runs.markRunning(UUID.randomUUID(), T0)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void theSchemaRejectsAReportStatusForAFailedRun() {
		UUID id = UUID.randomUUID();
		runs.insertPending(id, REQUEST, T0);

		assertThatThrownBy(() -> jdbc.sql("""
				UPDATE analysis_runs SET execution_status = 'FAILED', report_status = 'READY_FOR_REVIEW',
				       started_at = now(), completed_at = now(), duration_ms = 0, failure_type = 'UNEXPECTED_ERROR'
				WHERE id = :id""").param("id", id).update()).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void returnsNothingForAnUnknownId() {
		assertThat(runs.findRun(UUID.randomUUID())).isEmpty();
		assertThat(runs.findReport(UUID.randomUUID())).isEmpty();
	}

	private static EngineeringReport report(UUID id) {
		var technical = TechnicalQaFixtures.technicalSpecification();
		return new EngineeringReportAssembler().assemble(new AnalysisResult(id, T0, T0.plus(90, ChronoUnit.SECONDS),
				STAGES, technical, new ReviewOutcome.Completed(QualityReviewFixtures.review(technical))));
	}

}
