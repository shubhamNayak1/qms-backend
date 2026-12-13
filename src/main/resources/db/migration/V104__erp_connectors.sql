-- Phase 4 Stage 9H — ERP connector framework.
--
-- One row per connected external system (SAP / Oracle / other).
-- The row NEVER stores a credential. It stores a reference — the
-- name of the env var or secret ref the operator placed in Render's
-- secrets UI. Rotations happen in Render, not in the app.

CREATE TABLE IF NOT EXISTS qms_erp_connector (
    id BIGSERIAL PRIMARY KEY,

    code              VARCHAR(40)  NOT NULL,
    name              VARCHAR(120) NOT NULL,
    kind              VARCHAR(20)  NOT NULL
        CHECK (kind IN ('SAP', 'ORACLE', 'OTHER')),

    base_url          VARCHAR(400) NOT NULL,
    auth_method       VARCHAR(30)  NOT NULL DEFAULT 'BEARER'
        CHECK (auth_method IN ('NONE', 'BEARER', 'BASIC', 'API_KEY', 'OAUTH2_CC')),

    -- Reference to a credential stored outside the DB. Name of an
    -- environment variable or a Render secret-ref. The actual value
    -- is read at runtime; it is NEVER persisted here.
    credential_ref    VARCHAR(80),

    -- Optional per-connector tenancy / SAP client / Oracle schema.
    tenant            VARCHAR(80),

    -- Vendor-specific shape hints (JSON text so new fields do not
    -- need a schema change). Example: {"materialPath": "/api/materials/{code}"}.
    options_json      TEXT,

    enabled           BOOLEAN NOT NULL DEFAULT FALSE,
    last_ping_at      TIMESTAMP,
    last_ping_ok      BOOLEAN,
    last_ping_message VARCHAR(400),

    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    created_by   BIGINT,
    updated_by   BIGINT,
    is_deleted   BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_erp_connector_code UNIQUE (code)
);

CREATE INDEX IF NOT EXISTS idx_erp_connector_enabled
    ON qms_erp_connector (kind, enabled)
    WHERE is_deleted = FALSE;
