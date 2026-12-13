-- Phase 4 Stage 4 / Block #3 — Transfer Records.
--
-- When a user leaves a role (transferred, resigned, on long leave), their
-- in-flight QMS records must be re-assigned. qms_record_transfer logs the
-- bulk operation (from→to, scope, reason, counts per module), and the
-- service updates each record table's (assigned_to_id, assigned_to_name)
-- in a single transaction. Only non-terminal records are swept — CLOSED
-- and CANCELLED stay with their historical assignee.
--
-- Scope values: ALL | CAPA | DEVIATION | CHANGE_CONTROL | INCIDENT |
--               MARKET_COMPLAINT

CREATE TABLE IF NOT EXISTS qms_record_transfer (
    id            BIGSERIAL PRIMARY KEY,
    from_user_id  BIGINT NOT NULL REFERENCES users(id),
    to_user_id    BIGINT NOT NULL REFERENCES users(id),

    scope         VARCHAR(40) NOT NULL DEFAULT 'ALL',
    reason        TEXT NOT NULL,

    moved_capa              INTEGER NOT NULL DEFAULT 0,
    moved_deviation         INTEGER NOT NULL DEFAULT 0,
    moved_change_control    INTEGER NOT NULL DEFAULT 0,
    moved_incident          INTEGER NOT NULL DEFAULT 0,
    moved_market_complaint  INTEGER NOT NULL DEFAULT 0,

    executed_at   TIMESTAMP NOT NULL DEFAULT NOW(),
    executed_by   VARCHAR(100),

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    VARCHAR(100),
    updated_by    VARCHAR(100),
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT ck_transfer_distinct CHECK (from_user_id <> to_user_id)
);

CREATE INDEX IF NOT EXISTS idx_transfer_from ON qms_record_transfer (from_user_id, executed_at DESC);
CREATE INDEX IF NOT EXISTS idx_transfer_to   ON qms_record_transfer (to_user_id,   executed_at DESC);
