package com.reqpilot.reqpilot_ai.report;

import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.analysis.AnalysisFailedException;
import com.reqpilot.reqpilot_ai.analysis.AnalysisMetrics;
import com.reqpilot.reqpilot_ai.analysis.AnalysisOrchestrator;
import com.reqpilot.reqpilot_ai.analysis.AnalysisResult;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import com.reqpilot.reqpilot_ai.report.persistence.AnalysisRunRepository;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/**
 * Runs an analysis with its history in PostgreSQL:
 *
 * <pre>
 * tx: insert run PENDING            (before any LLM call; a database failure stops here)
 * tx: PENDING → RUNNING
 * no tx: orchestrator (four agents, LLM calls), report assembly and quality gate
 * tx: insert report + RUNNING → COMPLETED   (one transaction)
 *  or tx: → FAILED with completed stages and sanitized failure
 * </pre>
 *
 * A database failure after the insert is stored as {@code FAILED} ({@code DATABASE_ERROR}) if
 * possible and surfaces as {@link AnalysisStorageException}; runs left unfinished by a crash are
 * marked {@code INTERRUPTED} at the next start ({@link #failInterruptedRuns(Instant)}).
 *
 * <p>Not transactional on purpose: no database transaction is open while an LLM request runs. The
 * stored JSON report ({@code FULL} detail) is the canonical representation; Markdown is rendered
 * from it.
 */
@Service
public class AnalysisService {

	private static final Logger log = LoggerFactory.getLogger(AnalysisService.class);

	private final AnalysisOrchestrator orchestrator;

	private final EngineeringReportAssembler assembler;

	private final AnalysisRunRepository runs;

	private final AnalysisMetrics metrics;

	public AnalysisService(AnalysisOrchestrator orchestrator, EngineeringReportAssembler assembler,
			AnalysisRunRepository runs, AnalysisMetrics metrics) {
		this.orchestrator = orchestrator;
		this.assembler = assembler;
		this.runs = runs;
		this.metrics = metrics;
	}

	/**
	 * @return the complete ({@code FULL}) report, as stored
	 * @throws AnalysisFailedException if a stage failed (the run is stored as {@code FAILED})
	 * @throws ReportValidationFailedException if the report is structurally invalid (stored as
	 * {@code FAILED})
	 */
	public EngineeringReport analyse(AnalysisRequest request) {
		UUID id = UUID.randomUUID();
		// A database failure here stops the analysis before any LLM call (DataAccessException).
		runs.insertPending(id, request, now());
		Instant startedAt = now();
		List<StageExecution> completedStages = List.of();
		try {
			runs.markRunning(id, startedAt);
			AnalysisResult result = orchestrator.analyse(id, request);
			completedStages = result.stages();
			EngineeringReport report = assembler.assemble(result);
			Instant completedAt = now();
			long durationMs = millis(startedAt, completedAt);
			runs.markCompleted(id, report, result.stages(), completedAt, durationMs);
			metrics.workflowFinished(ExecutionStatus.COMPLETED, report.status().name(), null, durationMs);
			log.info("Analysis {} stored as COMPLETED with report status {} after {} ms", id, report.status(),
					durationMs);
			return report;
		}
		catch (AnalysisFailedException ex) {
			fail(id, startedAt, ex.getCompletedStages(), AnalysisFailure.of(ex.getFailedStage(), ex.getCause()));
			throw ex;
		}
		catch (DataAccessException ex) {
			AnalysisFailure failure = AnalysisFailure.of(null, ex);
			fail(id, startedAt, completedStages, failure);
			throw new AnalysisStorageException(id, failure.message());
		}
		// Errors too: a run must never stay RUNNING because of e.g. an OutOfMemoryError.
		catch (RuntimeException | Error ex) {
			fail(id, startedAt, completedStages, AnalysisFailure.of(null, ex));
			throw ex;
		}
	}

	/**
	 * Marks runs that a previous process left pending or running as {@code FAILED}
	 * ({@code INTERRUPTED}). Only runs created before {@code processStart} are affected, so analyses
	 * accepted by this process (the web server may already serve requests) are never touched. This
	 * application runs as a single instance: no other process can be working on older runs.
	 * @return the number of runs marked
	 */
	public int failInterruptedRuns(Instant processStart) {
		return runs.failUnfinished(AnalysisFailure.interrupted(), processStart, now());
	}

	public AnalysisRun run(UUID analysisId) {
		return runs.findRun(analysisId).orElseThrow(() -> new AnalysisNotFoundException(analysisId));
	}

	/**
	 * @return the stored report at the requested detail
	 * @throws AnalysisNotFoundException if no run has this id
	 * @throws ReportNotAvailableException if the run has no report (failed or not completed)
	 */
	public EngineeringReport report(UUID analysisId, ReportDetail detail) {
		return runs.findReport(analysisId)
			.map(report -> report.withDetail(detail))
			.orElseThrow(() -> new ReportNotAvailableException(analysisId, run(analysisId).executionStatus()));
	}

	/** Stores the failure; a database error here is logged and never hides the original failure. */
	private void fail(UUID id, Instant startedAt, List<StageExecution> completedStages, AnalysisFailure failure) {
		Instant completedAt = now();
		long durationMs = millis(startedAt, completedAt);
		metrics.workflowFinished(ExecutionStatus.FAILED, null, failure.type().name(), durationMs);
		try {
			if (runs.markFailed(id, completedStages, failure, completedAt, durationMs)) {
				log.info("Analysis {} stored as FAILED ({}{})", id, failure.type(), stageOf(failure.failedStage()));
			}
			else {
				log.warn("Analysis {} was already finished: FAILED not stored", id);
			}
		}
		catch (RuntimeException storeFailure) {
			log.error("Analysis {} failed ({}) and its FAILED state could not be stored: {}{}; it is marked "
					+ "INTERRUPTED at the next start", id, failure.type(), storeFailure.getClass().getName(),
					storeFailure instanceof DataAccessException database ? AnalysisFailure.sqlState(database) : "");
		}
	}

	private static String stageOf(@Nullable AnalysisStage stage) {
		return stage == null ? "" : " at " + stage;
	}

	/** Microseconds: the precision of {@code timestamptz}, so stored values read back unchanged. */
	private static Instant now() {
		return Instant.now().truncatedTo(ChronoUnit.MICROS);
	}

	private static long millis(Instant from, Instant to) {
		return Math.max(0, Duration.between(from, to).toMillis());
	}

}
