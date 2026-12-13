-- Phase 3 Block #15 — integration hub.
--
-- qms_integration_connector   per-system configuration row
-- qms_integration_message     every inbound / outbound payload
--                             (tempered to a size cap; head of blob
--                             is enough for audit). Drives retry and
--                             the admin UI.

CREATE TABLE IF NOT EXISTS qms_integration_connector (
    id BIGSERIAL PRIMARY KEY,
    code         VARCHAR(40) NOT NULL UNIQUE,
    name         VARCHAR(160) NOT NULL,
    kind         VARCHAR(20) NOT NULL
        CHECK (kind IN ('SAP','ORACLE_ERP','LIMS','MES','GENERIC_REST','GENERIC_SOAP')),
    direction    VARCHAR(10) NOT NULL DEFAULT 'BOTH'
        CHECK (direction IN ('INBOUND','OUTBOUND','BOTH')),

    base_url     VARCHAR(500),
    auth_scheme  VARCHAR(20) NOT NULL DEFAULT 'NONE'
        CHECK (auth_scheme IN ('NONE','BASIC','BEARER','OAUTH2_CC','MTLS','HMAC')),
    auth_secret_ref VARCHAR(200),              -- opaque pointer to the Vault / env entry
    config_json  TEXT,

    enabled      BOOLEAN NOT NULL DEFAULT FALSE,
    last_ok_at   TIMESTAMP,
    last_fail_at TIMESTAMP,
    last_error   TEXT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS qms_integration_message (
    id BIGSERIAL PRIMARY KEY,
    connector_id BIGINT NOT NULL REFERENCES qms_integration_connector(id),

    direction    VARCHAR(10) NOT NULL
        CHECK (direction IN ('INBOUND','OUTBOUND')),
    topic        VARCHAR(80) NOT NULL,          -- domain event name
    status       VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','SENT','ACKED','FAILED','RETRYING','DEAD')),

    external_ref VARCHAR(200),
    payload_json TEXT,
    response_json TEXT,
    http_status  INTEGER,
    attempts     INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMP,
    error_message TEXT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_int_msg_connector
    ON qms_integration_message (connector_id, status, created_at DESC)
    WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_int_msg_retry
    ON qms_integration_message (status, next_attempt_at)
    WHERE is_deleted = FALSE AND status IN ('PENDING','RETRYING');
