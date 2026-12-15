package com.reqpilot.reqpilot_ai.report.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import com.reqpilot.reqpilot_ai.agent.AnalysisRequest;
import com.reqpilot.reqpilot_ai.analysis.AnalysisStage;
import com.reqpilot.reqpilot_ai.analysis.ExecutionStatus;
import com.reqpilot.reqpilot_ai.analysis.StageExecution;
import com.reqpilot.reqpilot_ai.report.AnalysisFailure;
import com.reqpilot.reqpilot_ai.report.AnalysisRun;
import com.reqpilot.reqpilot_ai.report.EngineeringReport;
import com.reqpilot.reqpilot_ai.report.EngineeringReport.ReportStatus;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Access to {@code analysis_runs} and {@code analysis_reports}. Every method is one short
 * transaction (one statement, or two for {@link #markCompleted}); none may be called while an LLM
 * request is running inside the same transaction. Status transitions are guarded in SQL: a run
 * moves only {@code PENDING → RUNNING → COMPLETED | FAILED} (or {@code PENDING → FAILED}).
 */
@Repository
public class AnalysisRunRepository {

	private static final TypeReference<List<String>> STRINGS = new TypeReference<>() {
	};

	private static final TypeReference<List<StageExecution>> STAGES = new TypeReference<>() {
	};

	/** The JSON escape for NUL, preceded by an even number of backslashes (group 1): a real escape. */
	private static final Pattern NUL_ESCAPE = Pattern.compile("(?<!\\\\)((?:\\\\\\\\)*)\\\\u0000");

	private final JdbcClient jdbc;

	private final JsonMapper json;

	public AnalysisRunRepository(JdbcClient jdbc, JsonMapper json) {
		this.jdbc = jdbc;
		this.json = json;
	}

	public void insertPending(UUID id, AnalysisRequest request, Instant createdAt) {
		jdbc.sql("""
				INSERT INTO analysis_runs (id, project_key, feature_area_code, feature_brief, execution_status, created_at)
				VALUES (:id, :projectKey, :featureArea, :featureBrief, 'PENDING', :createdAt)""")
			.param("id", id)
			.param("projectKey", request.projectKey())
			.param("featureArea", request.featureAreaCode())
			.param("featureBrief", request.featureDescription())
			.param("createdAt", timestamp(createdAt))
			.update();
	}

	public void markRunning(UUID id, Instant startedAt) {
		int updated = jdbc.sql("""
				UPDATE analysis_runs SET execution_status = 'RUNNING', started_at = :startedAt
				WHERE id = :id AND execution_status = 'PENDING'""")
			.param("id", id)
			.param("startedAt", timestamp(startedAt))
			.update();
		requireTransition(updated, id, "RUNNING");
	}

	/**
	 * Stores the canonical report and marks the run {@code COMPLETED} in one transaction: a run is
	 * never completed without its report, and a report never exists for an unfinished run.
	 */
	@Transactional
	public void markCompleted(UUID id, EngineeringReport report, List<StageExecution> stages, Instant completedAt,
			long durationMs) {
		int updated = jdbc.sql("""
				UPDATE analysis_runs
				SET execution_status = 'COMPLETED', report_status = :reportStatus,
				    model_ids = CAST(:modelIds AS jsonb), prompt_versions = CAST(:promptVersions AS jsonb),
				    stages = CAST(:stages AS jsonb), completed_at = :completedAt, duration_ms = :durationMs
				WHERE id = :id AND execution_status = 'RUNNING'""")
			.param("id", id)
			.param("reportStatus", report.status().name())
			.param("modelIds", json.writeValueAsString(modelIds(stages)))
			.param("promptVersions", json.writeValueAsString(promptVersions(stages)))
			.param("stages", json.writeValueAsString(stages))
			.param("completedAt", timestamp(completedAt))
			.param("durationMs", durationMs)
			.update();
		requireTransition(updated, id, "COMPLETED");
		jdbc.sql("""
				INSERT INTO analysis_reports (analysis_id, report_status, schema_version, report)
				VALUES (:id, :reportStatus, :schemaVersion, CAST(:report AS jsonb))""")
			.param("id", id)
			.param("reportStatus", report.status().name())
			.param("schemaVersion", EngineeringReport.SCHEMA_VERSION)
			.param("report", jsonb(json.writeValueAsString(report)))
			.update();
	}

	/**
	 * Marks a pending or running run {@code FAILED} with its completed stages and sanitized failure.
	 * A run that is already finished is left unchanged.
	 * @return false if the run was already finished (or does not exist)
	 */
	public boolean markFailed(UUID id, List<StageExecution> stages, AnalysisFailure failure, Instant completedAt,
			long durationMs) {
		return jdbc.sql("""
				UPDATE analysis_runs
				SET execution_status = 'FAILED', started_at = COALESCE(started_at, :completedAt),
				    model_ids = CAST(:modelIds AS jsonb), prompt_versions = CAST(:promptVersions AS jsonb),
				    stages = CAST(:stages AS jsonb), failed_stage = :failedStage, failure_type = :failureType,
				    failure_message = :failureMessage, failure_violations = CAST(:violations AS jsonb),
				    completed_at = :completedAt, duration_ms = :durationMs
				WHERE id = :id AND execution_status IN ('PENDING', 'RUNNING')""")
			.param("id", id)
			.param("modelIds", json.writeValueAsString(modelIds(stages)))
			.param("promptVersions", json.writeValueAsString(promptVersions(stages)))
			.param("stages", json.writeValueAsString(stages))
			.param("failedStage", failure.failedStage() == null ? null : failure.failedStage().name())
			.param("failureType", failure.type().name())
			.param("failureMessage", failure.message())
			.param("violations", json.writeValueAsString(failure.violations()))
			.param("completedAt", timestamp(completedAt))
			.param("durationMs", durationMs)
			.update() == 1;
	}

	/**
	 * Marks every pending or running run created before {@code createdBefore} {@code FAILED} with the
	 * given failure; for recovery after a restart. Runs created later belong to the current process
	 * and are never touched. The duration is measured from the start (or creation) of each run.
	 * @return the number of runs marked
	 */
	public int failUnfinished(AnalysisFailure failure, Instant createdBefore, Instant completedAt) {
		return jdbc.sql("""
				UPDATE analysis_runs
				SET execution_status = 'FAILED', started_at = COALESCE(started_at, :completedAt),
				    failed_stage = NULL, failure_type = :failureType, failure_message = :failureMessage,
				    failure_violations = '[]'::jsonb, completed_at = :completedAt,
				    duration_ms = GREATEST(0, FLOOR(EXTRACT(EPOCH FROM (:completedAt - COALESCE(started_at, created_at))) * 1000))
				WHERE execution_status IN ('PENDING', 'RUNNING') AND created_at < :createdBefore""")
			.param("createdBefore", timestamp(createdBefore))
			.param("failureType", failure.type().name())
			.param("failureMessage", failure.message())
			.param("completedAt", timestamp(completedAt))
			.update();
	}

	/**
	 * PostgreSQL rejects the JSON escape for NUL in {@code jsonb} (and NUL in {@code text}). Model
	 * output may contain it, which would fail the completion after all LLM calls: it is replaced by
	 * U+FFFD. Only real escapes are replaced; an escaped backslash followed by "u0000" is text.
	 */
	static String jsonb(String json) {
		return NUL_ESCAPE.matcher(json).replaceAll("$1\\\\uFFFD");
	}

	public Optional<AnalysisRun> findRun(UUID id) {
		return jdbc.sql("""
				SELECT id, project_key, feature_area_code, feature_brief, execution_status, report_status, model_ids,
				       prompt_versions, stages, failed_stage, failure_type, failure_message, failure_violations,
				       created_at, started_at, completed_at, duration_ms
				FROM analysis_runs
				WHERE id = :id""")
			.param("id", id)
			.query((rs, rowNum) -> run(rs))
			.optional();
	}

	/** The stored canonical report ({@code FULL} detail) of a completed run. */
	public Optional<EngineeringReport> findReport(UUID id) {
		return jdbc.sql("SELECT report::text FROM analysis_reports WHERE analysis_id = :id")
			.param("id", id)
			.query(String.class)
			.optional()
			.map(report -> json.readValue(report, EngineeringReport.class));
	}

	private AnalysisRun run(ResultSet rs) throws SQLException {
		ExecutionStatus status = ExecutionStatus.valueOf(rs.getString("execution_status"));
		String reportStatus = rs.getString("report_status");
		String failureType = rs.getString("failure_type");
		AnalysisFailure failure = null;
		if (failureType != null) {
			String failedStage = rs.getString("failed_stage");
			String violations = rs.getString("failure_violations");
			failure = new AnalysisFailure(failedStage == null ? null : AnalysisStage.valueOf(failedStage),
					AnalysisFailure.Type.valueOf(failureType), Objects.toString(rs.getString("failure_message"), ""),
					violations == null ? List.of() : json.readValue(violations, STRINGS));
		}
		return new AnalysisRun(rs.getObject("id", UUID.class), rs.getString("project_key"),
				rs.getString("feature_area_code"), rs.getString("feature_brief"), status,
				reportStatus == null ? null : ReportStatus.valueOf(reportStatus),
				json.readValue(rs.getString("model_ids"), STRINGS), json.readValue(rs.getString("prompt_versions"), STRINGS),
				json.readValue(rs.getString("stages"), STAGES), failure, instant(rs, "created_at"),
				instant(rs, "started_at"), instant(rs, "completed_at"), rs.getObject("duration_ms", Long.class));
	}

	static List<String> modelIds(List<StageExecution> stages) {
		return stages.stream().flatMap(stage -> stage.usage().models().stream()).distinct().toList();
	}

	static List<String> promptVersions(List<StageExecution> stages) {
		return stages.stream().map(StageExecution::promptVersion).toList();
	}

	private static void requireTransition(int updated, UUID id, String target) {
		if (updated != 1) {
			throw new IllegalStateException("Analysis " + id + " cannot move to " + target + " from its current state");
		}
	}

	private static OffsetDateTime timestamp(Instant instant) {
		return instant.atOffset(ZoneOffset.UTC);
	}

	private static @Nullable Instant instant(ResultSet rs, String column) throws SQLException {
		OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
		return value == null ? null : value.toInstant();
	}

}
