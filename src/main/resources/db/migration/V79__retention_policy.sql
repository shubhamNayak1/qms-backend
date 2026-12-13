-- Phase 4 Stage 5C — Retention policy.
--
-- Per-recordType rule describing how long a closed record is kept before
-- the retention scheduler takes action.
--
-- action values:
--   NOOP     — keep the row, never touch (default, used for records still
--              under regulatory lookback)
--   ARCHIVE  — flip is_archived = true on the row; row stays in the DB
--              but is excluded from the default visibility filters
--   PURGE    — hard-delete the row and its child tables (change log,
--              signatures, attachments). The log of the purge itself
--              lives in the shared qms_retention_action_log table.
--
-- legal_hold = TRUE freezes the whole policy regardless of elapsed time.
-- Typical use: regulatory inspection in progress, nothing may be purged
-- or archived until the hold is lifted.

CREATE TABLE IF NOT EXISTS qms_retention_policy (
    id              BIGSERIAL PRIMARY KEY,
    record_type     VARCHAR(40)  NOT NULL,
    retention_days  INTEGER NOT NULL,
    action          VARCHAR(10)  NOT NULL
        CHECK (action IN ('NOOP', 'ARCHIVE', 'PURGE')),
    legal_hold      BOOLEAN NOT NULL DEFAULT FALSE,
    notes           TEXT,

    created_at      TIMESTAMP,
    updated_at      TIMESTAMP,
    created_by      VARCHAR(100),
    updated_by      VARCHAR(100),
    is_deleted      BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_retention_record_type UNIQUE (record_type),
    CONSTRAINT ck_retention_days_positive CHECK (retention_days > 0)
);

CREATE INDEX IF NOT EXISTS idx_retention_action_hold
    ON qms_retention_policy (action, legal_hold)
    WHERE is_deleted = FALSE;

-- Audit log of every retention action taken by the scheduler.
CREATE TABLE IF NOT EXISTS qms_retention_action_log (
    id              BIGSERIAL PRIMARY KEY,
    record_type     VARCHAR(40) NOT NULL,
    record_id       BIGINT       NOT NULL,
    record_number   VARCHAR(30),
    action          VARCHAR(10)  NOT NULL
        CHECK (action IN ('ARCHIVE', 'PURGE')),
    policy_id       BIGINT REFERENCES qms_retention_policy(id),
    executed_at     TIMESTAMP NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_retention_log_record
    ON qms_retention_action_log (record_type, record_id);
CREATE INDEX IF NOT EXISTS idx_retention_log_executed
    ON qms_retention_action_log (executed_at DESC);

-- is_archived flag on each in-flight QMS record table.
ALTER TABLE qms_capa             ADD COLUMN IF NOT EXISTS is_archived BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE qms_deviation        ADD COLUMN IF NOT EXISTS is_archived BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE qms_change_control   ADD COLUMN IF NOT EXISTS is_archived BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE qms_incident         ADD COLUMN IF NOT EXISTS is_archived BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE qms_market_complaint ADD COLUMN IF NOT EXISTS is_archived BOOLEAN NOT NULL DEFAULT FALSE;
