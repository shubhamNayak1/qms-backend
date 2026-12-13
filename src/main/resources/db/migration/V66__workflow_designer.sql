-- Phase 3 Block #16 — admin-editable workflow definitions.
--
-- qms_workflow_definition     one row per (record_type, version). Only
--                             one row per record_type is active at a
--                             time (enforced by a partial UNIQUE).
-- qms_workflow_transition     allowed state-to-state moves with the
--                             role gate expressed as a Spring EL-like
--                             string that the engine evaluates at
--                             runtime.

CREATE TABLE IF NOT EXISTS qms_workflow_definition (
    id BIGSERIAL PRIMARY KEY,
    record_type   VARCHAR(30) NOT NULL,
    version       INTEGER NOT NULL,
    name          VARCHAR(160) NOT NULL,
    is_active     BOOLEAN NOT NULL DEFAULT FALSE,
    narrative     TEXT,
    activated_at  TIMESTAMP,
    activated_by_id BIGINT,
    activated_by_name VARCHAR(150),

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_wf_def_type_version UNIQUE (record_type, version)
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_wf_active_one_per_type
    ON qms_workflow_definition (record_type)
    WHERE is_active = TRUE AND is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_workflow_transition (
    id BIGSERIAL PRIMARY KEY,
    definition_id BIGINT NOT NULL REFERENCES qms_workflow_definition(id),

    from_status   VARCHAR(40) NOT NULL,
    to_status     VARCHAR(40) NOT NULL,
    action_label  VARCHAR(80) NOT NULL,
    role_gate     VARCHAR(200),              -- CSV of required roles, e.g. "QA_MANAGER,SUPER_ADMIN"
    expression    VARCHAR(500),              -- optional SpEL guard
    require_esign BOOLEAN NOT NULL DEFAULT FALSE,
    sort_order    INTEGER NOT NULL DEFAULT 0,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_wf_trans UNIQUE (definition_id, from_status, to_status, action_label)
);

CREATE INDEX IF NOT EXISTS idx_wf_trans_def_from
    ON qms_workflow_transition (definition_id, from_status) WHERE is_deleted = FALSE;
