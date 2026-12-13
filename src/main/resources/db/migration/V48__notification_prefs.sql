-- Phase 2 Block #18 — in-app notification preferences.
--
-- Two row shapes in the same table so a single query returns the effective
-- settings for a user:
--   scope = 'USER'  → per-user overrides (scope_id = user_id)
--   scope = 'DEPT'  → department-wide defaults set by the HOD (scope_id = department_id)
--
-- Resolution: USER row wins; absence falls back to DEPT; absence falls back
-- to "muted = false" so new events are visible by default.

CREATE TABLE IF NOT EXISTS notification_prefs (
    id                 BIGSERIAL PRIMARY KEY,
    scope              VARCHAR(10) NOT NULL CHECK (scope IN ('USER', 'DEPT')),
    scope_id           BIGINT NOT NULL,
    event_code         VARCHAR(80) NOT NULL,
    muted              BOOLEAN NOT NULL DEFAULT FALSE,
    snoozed_until      TIMESTAMP NULL,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_prefs UNIQUE (scope, scope_id, event_code)
);

CREATE INDEX IF NOT EXISTS idx_prefs_scope ON notification_prefs (scope, scope_id);

COMMENT ON TABLE notification_prefs IS
  'Per-user mute / snooze on specific notification event codes, plus dept-wide defaults set by the HOD (Block #18).';
