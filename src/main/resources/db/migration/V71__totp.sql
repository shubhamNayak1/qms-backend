-- Phase 4 Stage 3A — TOTP (Google Authenticator) second factor.
--
-- One row per user (UNIQUE). The secret is a Base32-encoded
-- random 20-byte value readable by any RFC-6238 app
-- (Google Authenticator, Authy, 1Password, Microsoft).
-- "confirmed" flips to TRUE once the user has entered a valid
-- code from their app — until then, enrolment is in-flight and
-- the record is not trusted at login.
--
-- qms_totp_recovery_code stores one row per single-use fallback
-- code. consumed_at flips when the code is used (deleted-on-use
-- would strip the audit trail).

CREATE TABLE IF NOT EXISTS qms_totp_credential (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL UNIQUE,

    secret_base32 VARCHAR(64) NOT NULL,
    digits        INTEGER NOT NULL DEFAULT 6 CHECK (digits IN (6, 8)),
    period_seconds INTEGER NOT NULL DEFAULT 30 CHECK (period_seconds IN (30, 60)),
    algorithm     VARCHAR(10) NOT NULL DEFAULT 'SHA1'
        CHECK (algorithm IN ('SHA1','SHA256','SHA512')),

    confirmed     BOOLEAN NOT NULL DEFAULT FALSE,
    disabled      BOOLEAN NOT NULL DEFAULT FALSE,

    confirmed_at  TIMESTAMP,
    last_used_at  TIMESTAMP,
    last_used_window BIGINT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_totp_user
    ON qms_totp_credential (user_id) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_totp_recovery_code (
    id BIGSERIAL PRIMARY KEY,
    credential_id BIGINT NOT NULL REFERENCES qms_totp_credential(id),

    code_hash VARCHAR(100) NOT NULL,   -- BCrypt / Argon2 of the raw code
    consumed_at TIMESTAMP,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_totp_rc_credential
    ON qms_totp_recovery_code (credential_id) WHERE is_deleted = FALSE;
