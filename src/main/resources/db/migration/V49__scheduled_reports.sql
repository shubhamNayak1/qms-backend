-- Phase 2 Block #21 — user-configurable scheduled reports.
--
-- scheduled_reports      user-registered "run this report on this cron"
-- scheduled_report_runs  history of executions, one row per fire. The
--                        runs table carries a soft file_ref pointer so a
--                        download link can be assembled later.

CREATE TABLE IF NOT EXISTS scheduled_reports (
    id               BIGSERIAL PRIMARY KEY,
    name             VARCHAR(160) NOT NULL,
    report_type      VARCHAR(80)  NOT NULL,        -- CAPA_SUMMARY, DEVIATION_SUMMARY, DASHBOARD, …
    cron_expression  VARCHAR(80)  NOT NULL,        -- Spring 6-field cron
    recipients       TEXT         NOT NULL,        -- comma-separated usernames or emails
    params_json      TEXT         NULL,            -- optional filter blob
    enabled          BOOLEAN      NOT NULL DEFAULT TRUE,
    last_run_at      TIMESTAMP    NULL,
    next_run_at      TIMESTAMP    NULL,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_sr_enabled_next
    ON scheduled_reports (enabled, next_run_at)
    WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS scheduled_report_runs (
    id                  BIGSERIAL PRIMARY KEY,
    scheduled_report_id BIGINT       NOT NULL,
    started_at          TIMESTAMP    NOT NULL DEFAULT NOW(),
    finished_at         TIMESTAMP    NULL,
    status              VARCHAR(20)  NOT NULL CHECK (status IN ('PENDING','RUNNING','DONE','FAILED')),
    file_ref            VARCHAR(500) NULL,
    error_message       TEXT         NULL,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT fk_srr_report FOREIGN KEY (scheduled_report_id)
        REFERENCES scheduled_reports(id) ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_srr_report_recent
    ON scheduled_report_runs (scheduled_report_id, started_at DESC);
