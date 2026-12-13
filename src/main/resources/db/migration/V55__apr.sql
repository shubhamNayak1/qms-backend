-- Phase 3 Block #4 — Annual Product Review / Product Quality Review.
--
-- One row per product × review window (annual, semi-annual or ad-hoc).
-- status walks DRAFT → GENERATED → UNDER_REVIEW → APPROVED → CLOSED
-- (or REJECTED). pdf_ref stores the storage reference of the rendered
-- report so an APR can be regenerated and the old render stays linked
-- in the audit view.
--
-- The counts_json column is a small denormalisation: the service
-- aggregates deviations / CAPAs / CC / complaints / OOS / OOT for the
-- window at generation time and stores the summary so later reads are
-- O(1). The authoritative data stays in the source modules.

CREATE TABLE IF NOT EXISTS qms_apr (
    id BIGSERIAL PRIMARY KEY,

    apr_number     VARCHAR(30) NOT NULL UNIQUE,
    product_name   VARCHAR(200) NOT NULL,
    period_from    DATE NOT NULL,
    period_to      DATE NOT NULL,

    status         VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT','GENERATED','UNDER_REVIEW','APPROVED','REJECTED','CLOSED')),

    narrative      TEXT,
    counts_json    TEXT,
    pdf_ref        VARCHAR(500),

    raised_by_id      BIGINT,
    raised_by_name    VARCHAR(150),
    approved_by_id    BIGINT,
    approved_by_name  VARCHAR(150),

    generated_at   TIMESTAMP,
    approved_at    TIMESTAMP,
    closed_at      TIMESTAMP,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT ck_apr_period CHECK (period_to >= period_from)
);

CREATE INDEX IF NOT EXISTS idx_apr_product_window
    ON qms_apr (product_name, period_to DESC) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_apr_status
    ON qms_apr (status) WHERE is_deleted = FALSE;
