-- Phase 4 Stage 1D — Column-level audit capture for every record write.
--
-- One row per changed column per write. A single update with 5
-- changed fields produces 5 rows, each naming old_value and
-- new_value. Rows are append-only and are the source of truth
-- for the per-record Audit tab (Phase 4 Stage 1E, read side)
-- and the regulatory evidence bundle (Phase 4 Stage 5).

CREATE TABLE IF NOT EXISTS qms_record_change_log (
    id BIGSERIAL PRIMARY KEY,

    record_type   VARCHAR(30)  NOT NULL,
    record_id     BIGINT       NOT NULL,
    record_number VARCHAR(80),                  -- denormalised copy so a
                                                -- deleted record's audit
                                                -- stays readable
    field_key     VARCHAR(120) NOT NULL,
    field_label   VARCHAR(200),

    change_kind   VARCHAR(20) NOT NULL DEFAULT 'UPDATE'
        CHECK (change_kind IN ('CREATE','UPDATE','DELETE','STATUS','COMMENT','ATTACHMENT')),

    old_value     TEXT,
    new_value     TEXT,

    changed_at    TIMESTAMP   NOT NULL,
    changed_by_id BIGINT,
    changed_by_name VARCHAR(150),

    reason        VARCHAR(400),                 -- free-text justification
    electronic_sig_id BIGINT,                   -- when captured through
                                                -- the 21 CFR Part 11 e-sign
                                                -- path, FK is loose by design

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_rcl_record
    ON qms_record_change_log (record_type, record_id, changed_at DESC)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_rcl_actor
    ON qms_record_change_log (changed_by_id, changed_at DESC)
    WHERE is_deleted = FALSE;
