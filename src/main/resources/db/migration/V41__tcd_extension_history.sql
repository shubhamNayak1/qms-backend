-- Phase 2 Block #7: target-date extension depth
--
-- Up to now a QMS record kept only its MOST RECENT extension in the
-- target_date_extension_* columns on qms_<module>. That lost the chain
-- when a record was extended more than once, which auditors need for
-- "why did this CAPA slip 90 days in three steps?" questions.
--
-- This table stores one row per extension *request* — PENDING, APPROVED
-- or REJECTED — with pointers back to the actor at each step. The
-- existing qms_<module>.target_date_extension_* columns keep working as
-- the denormalised "current state" view (and continue to drive overdue
-- checks); this table is the audit-grade history.

CREATE TABLE IF NOT EXISTS qms_tcd_extension_history (
    id                   BIGSERIAL PRIMARY KEY,
    record_type          VARCHAR(30) NOT NULL,       -- CAPA / DEVIATION / ...
    record_id            BIGINT      NOT NULL,
    previous_target_date DATE,                       -- snapshot at request time
    requested_date       DATE        NOT NULL,       -- new date the actor asked for

    reason_code          VARCHAR(30) NOT NULL        -- enum (see below)
        CHECK (reason_code IN (
            'REGULATORY', 'RESOURCE', 'SCOPE_CHANGE',
            'INVESTIGATION_DEPTH', 'DEPENDENCY', 'OTHER'
        )),
    reason_text          TEXT        NOT NULL,       -- free-text narrative

    status               VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),

    requested_by_id      BIGINT      NOT NULL,
    requested_at         TIMESTAMP   NOT NULL DEFAULT NOW(),
    decided_by_id        BIGINT,
    decided_at           TIMESTAMP,
    decision_remark      TEXT,

    created_at           TIMESTAMP   NOT NULL DEFAULT NOW(),
    updated_at           TIMESTAMP   NOT NULL DEFAULT NOW(),
    created_by           VARCHAR(100),
    updated_by           VARCHAR(100),
    is_deleted           BOOLEAN     NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_tcdh_record
    ON qms_tcd_extension_history (record_type, record_id)
 WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_tcdh_pending
    ON qms_tcd_extension_history (record_type, record_id)
 WHERE is_deleted = FALSE AND status = 'PENDING';

COMMENT ON TABLE  qms_tcd_extension_history IS
    'Audit-grade history of every target-date extension request on any QMS record. The one-row-per-record view stays on qms_<module>.target_date_extension_*.';
COMMENT ON COLUMN qms_tcd_extension_history.reason_code IS
    'Enum: REGULATORY / RESOURCE / SCOPE_CHANGE / INVESTIGATION_DEPTH / DEPENDENCY / OTHER';
