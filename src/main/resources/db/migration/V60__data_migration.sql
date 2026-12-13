-- Phase 3 Block #10 — legacy-data migration ledger.
--
-- qms_migration_job   one row per import batch (CSV uploaded, kind,
--                     mapping). Keeps counts + the last error so the
--                     admin UI can show what happened.
-- qms_migration_row   per-row outcome; carries source payload JSON,
--                     target record id (when successful), and the
--                     error message (when not).
--
-- Attachments reuse the existing qms_record_attachments machinery —
-- rows just reference the created target record.

CREATE TABLE IF NOT EXISTS qms_migration_job (
    id BIGSERIAL PRIMARY KEY,

    job_number       VARCHAR(30) NOT NULL UNIQUE,
    target_kind      VARCHAR(30) NOT NULL
        CHECK (target_kind IN ('CAPA','DEVIATION','INCIDENT','CHANGE_CONTROL',
                               'MARKET_COMPLAINT','OOS','SUPPLIER','EQUIPMENT')),
    source_label     VARCHAR(200),
    mapping_json     TEXT,

    status           VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT','VALIDATED','RUNNING','COMPLETED','PARTIAL','FAILED')),

    total_rows       INTEGER NOT NULL DEFAULT 0,
    success_rows     INTEGER NOT NULL DEFAULT 0,
    failed_rows      INTEGER NOT NULL DEFAULT 0,

    uploaded_at      TIMESTAMP,
    completed_at     TIMESTAMP,
    uploaded_by_id   BIGINT,
    uploaded_by_name VARCHAR(150),

    last_error       TEXT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_mig_job_status
    ON qms_migration_job (status) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_migration_row (
    id BIGSERIAL PRIMARY KEY,
    job_id      BIGINT NOT NULL REFERENCES qms_migration_job(id),

    row_index   INTEGER NOT NULL,
    source_json TEXT,

    outcome     VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (outcome IN ('PENDING','SUCCESS','FAILED','SKIPPED')),
    target_record_id      BIGINT,
    target_record_number  VARCHAR(50),
    error_message         TEXT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_mig_row UNIQUE (job_id, row_index)
);

CREATE INDEX IF NOT EXISTS idx_mig_row_job
    ON qms_migration_row (job_id, outcome) WHERE is_deleted = FALSE;
