-- Phase 4 Stage 4 / Block #2 — Delegate / Out-of-Office.
--
-- During a date range a user ("grantor") delegates their actions to another
-- user ("delegate"). The permission resolver, task router and workflow
-- engine all consult the active delegation for the grantor on the clock
-- date; the delegate is told of the handover, and every grant/revoke is
-- audited via record_change_log.
--
-- status transitions:
--   SCHEDULED  → ACTIVE (when start_at reaches now)
--   ACTIVE     → EXPIRED (when end_at passes)
--   SCHEDULED/ACTIVE → REVOKED (grantor or admin revokes early)

CREATE TABLE IF NOT EXISTS qms_user_delegation (
    id           BIGSERIAL PRIMARY KEY,
    grantor_id   BIGINT NOT NULL REFERENCES users(id),
    delegate_id  BIGINT NOT NULL REFERENCES users(id),

    start_at     TIMESTAMP NOT NULL,
    end_at       TIMESTAMP NOT NULL,

    scope        VARCHAR(20) NOT NULL DEFAULT 'ALL'
        CHECK (scope IN ('ALL', 'APPROVALS', 'TASKS')),
    reason       TEXT,

    status       VARCHAR(20) NOT NULL DEFAULT 'SCHEDULED'
        CHECK (status IN ('SCHEDULED', 'ACTIVE', 'EXPIRED', 'REVOKED')),
    revoked_at   TIMESTAMP,
    revoked_by   BIGINT REFERENCES users(id),

    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    created_by   VARCHAR(100),
    updated_by   VARCHAR(100),
    is_deleted   BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT ck_deleg_range CHECK (end_at > start_at),
    CONSTRAINT ck_deleg_self  CHECK (grantor_id <> delegate_id)
);

CREATE INDEX IF NOT EXISTS idx_deleg_grantor_active
    ON qms_user_delegation (grantor_id, status)
    WHERE is_deleted = FALSE AND status IN ('SCHEDULED', 'ACTIVE');
CREATE INDEX IF NOT EXISTS idx_deleg_delegate_active
    ON qms_user_delegation (delegate_id, status)
    WHERE is_deleted = FALSE AND status IN ('SCHEDULED', 'ACTIVE');
CREATE INDEX IF NOT EXISTS idx_deleg_window
    ON qms_user_delegation (start_at, end_at)
    WHERE is_deleted = FALSE AND status IN ('SCHEDULED', 'ACTIVE');
