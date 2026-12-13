-- Phase 2 Block #25 — user_sessions ledger.
--
-- Backs: admin "active sessions" list, sign-out-everywhere, and a
-- concurrent-session limit. Rows are live metadata rather than the
-- token itself (the JWT still signs its own payload) — a session is
-- considered revoked when revoked_at is non-null OR last_seen_at is
-- older than the configured idle window.

CREATE TABLE IF NOT EXISTS user_sessions (
    id             BIGSERIAL PRIMARY KEY,
    user_id        BIGINT       NOT NULL,
    session_key    VARCHAR(80)  NOT NULL,          -- opaque session id surfaced in JWT jti claim
    device_label   VARCHAR(120) NULL,              -- "Chrome on macOS", "Edge on Windows", …
    ip_address     VARCHAR(64)  NULL,
    user_agent     VARCHAR(500) NULL,
    created_at_ts  TIMESTAMP    NOT NULL DEFAULT NOW(),
    last_seen_at   TIMESTAMP    NOT NULL DEFAULT NOW(),
    expires_at     TIMESTAMP    NOT NULL,
    revoked_at     TIMESTAMP    NULL,
    revoked_reason VARCHAR(80)  NULL,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_user_sessions_key UNIQUE (session_key)
);

CREATE INDEX IF NOT EXISTS idx_user_sessions_user_active
    ON user_sessions (user_id, revoked_at, last_seen_at DESC);
