-- Phase 4 Stage 10B — Management Review KPI pack.
--
-- One row per auto-generated (or manually-run) management review report.
-- The service aggregates counts/percentages out of bi_qms_records +
-- bi_qms_monthly for a time window, renders a PDF, and writes the summary
-- JSON alongside the pdf_ref so the list page can show KPI chips without
-- re-opening the PDF.
--
-- Scheduler runs 06:00 Asia/Kolkata on the 1st of each month and covers
-- the previous calendar month. Manual runs via POST /generate pick any
-- window and are allowed for SUPER_ADMIN / QA_HEAD / QA_MANAGER.

CREATE TABLE IF NOT EXISTS qms_management_review (
    id BIGSERIAL PRIMARY KEY,

    report_number   VARCHAR(40) NOT NULL UNIQUE,
    title           VARCHAR(255) NOT NULL,
    period_from     DATE NOT NULL,
    period_to       DATE NOT NULL,

    kind            VARCHAR(20) NOT NULL DEFAULT 'MONTHLY'
        CHECK (kind IN ('MONTHLY','QUARTERLY','AD_HOC')),

    -- Serialised summary of the KPIs the PDF renders. Kept so the list
    -- page can show badges without re-parsing the PDF.
    summary_json    TEXT,

    pdf_ref         VARCHAR(500),         -- storage pointer or inline-blob id

    generated_at    TIMESTAMP NOT NULL,
    generated_by_id BIGINT,
    generated_by_name VARCHAR(150),

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT ck_mr_period CHECK (period_to >= period_from)
);

CREATE INDEX IF NOT EXISTS idx_mr_period ON qms_management_review (period_to DESC) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_mr_kind   ON qms_management_review (kind)            WHERE is_deleted = FALSE;

-- The rendered PDF body lives inline rather than on object storage for two
-- reasons: (i) the pack is small (dozens of KB), (ii) an on-prem deployment
-- without S3 still needs to serve it. Downloading streams this column.
CREATE TABLE IF NOT EXISTS qms_management_review_blob (
    review_id  BIGINT PRIMARY KEY REFERENCES qms_management_review(id) ON DELETE CASCADE,
    body       BYTEA NOT NULL,
    size_bytes INTEGER NOT NULL,
    mime_type  VARCHAR(80) NOT NULL DEFAULT 'application/pdf'
);
