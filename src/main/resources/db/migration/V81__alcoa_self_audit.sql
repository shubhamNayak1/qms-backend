-- Phase 4 Stage 5F — ALCOA+ data-integrity self-audit.
--
-- Pharma data-integrity frameworks (MHRA 2018, FDA 2018, WHO 2021)
-- require periodic evidence that the QMS itself keeps records that are:
--   A ttributable  — every change ties to a real actor
--   L egible       — every change has a readable field label / value
--   C ontemporaneous — changed_at tracks the actual edit, not backdated
--   O riginal      — the audit trail is append-only (not mutated)
--   A ccurate      — mandatory fields are populated
--   +
--   C omplete      — every record has its full history (no orphan changes)
--   C onsistent    — in-flight records have a valid status + assignee
--   E nduring      — retention policies exist for every record type
--   A vailable     — the DB itself is reachable + the scheduler ran recently
--
-- The scheduler writes one "run" per invocation and zero-or-more
-- "finding" rows. Admin UI lists runs + their findings; QA signs off
-- on each run as part of the quarterly data-integrity review.
--
-- severity:
--   INFO  — observation only (e.g. no retention policy configured)
--   WARN  — likely issue, needs triage
--   FAIL  — definite ALCOA+ violation, needs remediation

CREATE TABLE IF NOT EXISTS qms_alcoa_audit_run (
    id              BIGSERIAL PRIMARY KEY,
    started_at      TIMESTAMP NOT NULL DEFAULT NOW(),
    completed_at    TIMESTAMP,
    triggered_by    VARCHAR(100),
    duration_ms     INTEGER,

    checks_run      INTEGER NOT NULL DEFAULT 0,
    findings_info   INTEGER NOT NULL DEFAULT 0,
    findings_warn   INTEGER NOT NULL DEFAULT 0,
    findings_fail   INTEGER NOT NULL DEFAULT 0,

    is_deleted      BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_alcoa_run_started
    ON qms_alcoa_audit_run (started_at DESC);

CREATE TABLE IF NOT EXISTS qms_alcoa_audit_finding (
    id              BIGSERIAL PRIMARY KEY,
    run_id          BIGINT NOT NULL REFERENCES qms_alcoa_audit_run(id),
    principle       VARCHAR(20) NOT NULL
        CHECK (principle IN ('ATTRIBUTABLE','LEGIBLE','CONTEMPORANEOUS','ORIGINAL',
                             'ACCURATE','COMPLETE','CONSISTENT','ENDURING','AVAILABLE')),
    check_key       VARCHAR(80) NOT NULL,
    severity        VARCHAR(10) NOT NULL
        CHECK (severity IN ('INFO','WARN','FAIL')),
    affected_count  INTEGER NOT NULL DEFAULT 0,
    message         TEXT NOT NULL,
    sample_json     TEXT,

    is_deleted      BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_alcoa_finding_run
    ON qms_alcoa_audit_finding (run_id, severity, principle);
