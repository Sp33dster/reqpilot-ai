-- Analysis history (module: report). One row per analysis run, written before the first LLM call
-- and updated at every status transition in short transactions; never inside an LLM call.
-- project_key and feature_area_code are not foreign keys: a run for an unknown project is kept as
-- FAILED, and the history must survive changes of the requirements data.
CREATE TABLE analysis_runs
(
    id                 uuid PRIMARY KEY,
    project_key        varchar(32) NOT NULL,
    feature_area_code  varchar(32) NOT NULL,
    feature_brief      text        NOT NULL,
    execution_status   varchar(16) NOT NULL,
    report_status      varchar(32),
    -- Model ids reported by the provider (chat and embedding), in first-use order.
    model_ids          jsonb       NOT NULL DEFAULT '[]',
    -- Prompt template versions of the completed stages, in stage order.
    prompt_versions    jsonb       NOT NULL DEFAULT '[]',
    -- Completed stages: stage, agent, promptVersion, durationMs, usage (models, optional tokens).
    stages             jsonb       NOT NULL DEFAULT '[]',
    -- Sanitized failure: stage, a fixed failure type, a safe message (ids, fields and exception
    -- types only) and validation violations. Never prompts, model output or provider bodies.
    failed_stage       varchar(32),
    failure_type       varchar(32),
    failure_message    varchar(2000),
    failure_violations jsonb,
    created_at         timestamptz NOT NULL,
    started_at         timestamptz,
    completed_at       timestamptz,
    duration_ms        bigint,

    CONSTRAINT ck_analysis_runs_project_key CHECK (project_key ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    CONSTRAINT ck_analysis_runs_feature_area CHECK (feature_area_code ~ '^[A-Z][A-Z0-9_]{1,31}$'),
    CONSTRAINT ck_analysis_runs_execution_status
        CHECK (execution_status IN ('PENDING', 'RUNNING', 'COMPLETED', 'FAILED')),
    CONSTRAINT ck_analysis_runs_report_status
        CHECK (report_status IN ('READY_FOR_REVIEW', 'NEEDS_CLARIFICATION', 'REVISION_REQUIRED')),
    -- A report status exists exactly for a completed run; FAILED is never a report status.
    CONSTRAINT ck_analysis_runs_report_status_when_completed
        CHECK ((execution_status = 'COMPLETED') = (report_status IS NOT NULL)),
    CONSTRAINT ck_analysis_runs_started CHECK ((execution_status = 'PENDING') = (started_at IS NULL)),
    CONSTRAINT ck_analysis_runs_finished
        CHECK ((execution_status IN ('COMPLETED', 'FAILED')) = (completed_at IS NOT NULL AND duration_ms IS NOT NULL)),
    CONSTRAINT ck_analysis_runs_failure
        CHECK ((execution_status = 'FAILED') = (failure_type IS NOT NULL)),
    CONSTRAINT ck_analysis_runs_duration CHECK (duration_ms >= 0),
    CONSTRAINT ck_analysis_runs_json_arrays CHECK (jsonb_typeof(model_ids) = 'array'
        AND jsonb_typeof(prompt_versions) = 'array' AND jsonb_typeof(stages) = 'array')
);

-- History of a project, newest first.
CREATE INDEX ix_analysis_runs_project_created ON analysis_runs (project_key, created_at DESC);

-- The canonical report (JSON) of a completed run, written in the same transaction that marks the
-- run COMPLETED. Markdown is rendered from it on request and never stored.
CREATE TABLE analysis_reports
(
    analysis_id    uuid PRIMARY KEY,
    report_status  varchar(32) NOT NULL,
    schema_version integer     NOT NULL,
    report         jsonb       NOT NULL,
    created_at     timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT fk_analysis_reports_run FOREIGN KEY (analysis_id) REFERENCES analysis_runs (id) ON DELETE CASCADE,
    CONSTRAINT ck_analysis_reports_status
        CHECK (report_status IN ('READY_FOR_REVIEW', 'NEEDS_CLARIFICATION', 'REVISION_REQUIRED')),
    CONSTRAINT ck_analysis_reports_schema_version CHECK (schema_version > 0),
    CONSTRAINT ck_analysis_reports_is_object CHECK (jsonb_typeof(report) = 'object')
);
