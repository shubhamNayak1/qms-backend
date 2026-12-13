-- Phase 2 Block #13 — optional expiry on user permission overrides.
-- Supports time-boxed grants (e.g. "give Jane APPROVE_CAPA for 30 days
-- while Bob is on leave"). NULL means the override is permanent, which
-- matches historic behaviour.

ALTER TABLE user_permissions
    ADD COLUMN IF NOT EXISTS expires_at TIMESTAMP NULL;

CREATE INDEX IF NOT EXISTS idx_up_expires
    ON user_permissions (expires_at)
    WHERE expires_at IS NOT NULL;

COMMENT ON COLUMN user_permissions.expires_at IS
  'Optional expiry (UTC). NULL = permanent. CustomUserDetailsService ignores rows past this timestamp.';
