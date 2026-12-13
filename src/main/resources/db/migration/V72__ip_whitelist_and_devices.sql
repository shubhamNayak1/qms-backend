-- Phase 4 Stage 3B/C — IP whitelist rules + known-device registry.
--
-- qms_ip_whitelist
--   scope = GLOBAL : applies to every user. If ANY GLOBAL ALLOW
--                    row exists, logins from IPs not in any
--                    GLOBAL ALLOW rule are rejected.
--   scope = ROLE   : applies to users holding role_name. Same
--                    allow-list semantics.
--   scope = USER   : applies to one user_id. Same semantics.
--   mode  = ALLOW  : the only mode for now; DENY left for later.
--   cidr           : "10.0.0.0/24" or "203.0.113.42/32".
--
-- qms_known_device
--   One row per (user_id, device_fingerprint). Fingerprint is a
--   SHA-256 of (user-agent + accept-language + IP /24). On login
--   a lookup decides whether a new-device email is sent.

CREATE TABLE IF NOT EXISTS qms_ip_whitelist (
    id BIGSERIAL PRIMARY KEY,

    scope      VARCHAR(10) NOT NULL CHECK (scope IN ('GLOBAL','ROLE','USER')),
    mode       VARCHAR(10) NOT NULL DEFAULT 'ALLOW' CHECK (mode IN ('ALLOW','DENY')),

    role_name  VARCHAR(80),
    user_id    BIGINT,

    cidr       VARCHAR(45) NOT NULL,
    label      VARCHAR(160),
    enabled    BOOLEAN NOT NULL DEFAULT TRUE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_ipwl_scope_enabled
    ON qms_ip_whitelist (scope, enabled) WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_ipwl_user
    ON qms_ip_whitelist (user_id) WHERE is_deleted = FALSE AND scope = 'USER';

CREATE INDEX IF NOT EXISTS idx_ipwl_role
    ON qms_ip_whitelist (role_name) WHERE is_deleted = FALSE AND scope = 'ROLE';

CREATE TABLE IF NOT EXISTS qms_known_device (
    id BIGSERIAL PRIMARY KEY,

    user_id            BIGINT NOT NULL,
    device_fingerprint VARCHAR(80) NOT NULL,

    user_agent  VARCHAR(400),
    ip_subnet   VARCHAR(45),     -- /24 for IPv4, /56 for IPv6; UI shows as subnet not full IP
    label       VARCHAR(160),

    first_seen_at TIMESTAMP NOT NULL,
    last_seen_at  TIMESTAMP NOT NULL,
    login_count   BIGINT NOT NULL DEFAULT 1,

    trusted     BOOLEAN NOT NULL DEFAULT FALSE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_kd_user_fp UNIQUE (user_id, device_fingerprint)
);

CREATE INDEX IF NOT EXISTS idx_kd_user
    ON qms_known_device (user_id) WHERE is_deleted = FALSE;
