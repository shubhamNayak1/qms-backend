-- Phase 4 Stage 1C — Field visibility per role.
--
-- One row per (record_type, field_key, role_name). The role sees
-- the field only if visible = TRUE, and can write it only if
-- editable = TRUE. If no row exists the UI falls back to full
-- visibility + editability (hide-by-opt-in, safer default).
--
-- Field keys cover both the built-in record fields (e.g.
-- "financial_impact") and custom fields authored through V67 —
-- the registry is the same table.

CREATE TABLE IF NOT EXISTS qms_field_visibility (
    id BIGSERIAL PRIMARY KEY,

    record_type   VARCHAR(30) NOT NULL,
    field_key     VARCHAR(120) NOT NULL,
    role_name     VARCHAR(80) NOT NULL,

    visible       BOOLEAN NOT NULL DEFAULT TRUE,
    editable      BOOLEAN NOT NULL DEFAULT TRUE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_fvis_triple UNIQUE (record_type, field_key, role_name)
);

CREATE INDEX IF NOT EXISTS idx_fvis_type_role
    ON qms_field_visibility (record_type, role_name)
    WHERE is_deleted = FALSE;
