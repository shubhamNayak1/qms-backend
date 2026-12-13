-- Phase 4 Stage 1A — Admin-defined custom fields per record type.
--
-- qms_custom_field_definition   admin-authored field. Keyed by
--                               (record_type, field_key). Carries
--                               data-type, required/enabled flags,
--                               picklist options, sort order.
-- qms_custom_field_value        one row per (record_type, record_id,
--                               field_key). Polymorphic — one table
--                               serves every module so adding a new
--                               record type needs no schema change.
--                               Values live as TEXT; the service
--                               coerces on read/write against the
--                               definition's data_type.

CREATE TABLE IF NOT EXISTS qms_custom_field_definition (
    id BIGSERIAL PRIMARY KEY,

    record_type   VARCHAR(30)  NOT NULL,
    field_key     VARCHAR(80)  NOT NULL,    -- machine key (snake_case)
    label         VARCHAR(160) NOT NULL,

    data_type     VARCHAR(20) NOT NULL DEFAULT 'STRING'
        CHECK (data_type IN ('STRING','TEXT','NUMBER','BOOLEAN','DATE','DATETIME','PICKLIST','MULTIPICKLIST')),

    required      BOOLEAN NOT NULL DEFAULT FALSE,
    enabled       BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order    INTEGER NOT NULL DEFAULT 0,

    help_text     TEXT,
    options_json  TEXT,                      -- array of {value,label} for picklists
    regex_pattern VARCHAR(400),              -- optional validation regex for STRING/TEXT
    min_value     NUMERIC,
    max_value     NUMERIC,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_cf_def_type_key UNIQUE (record_type, field_key)
);

CREATE INDEX IF NOT EXISTS idx_cf_def_type
    ON qms_custom_field_definition (record_type) WHERE is_deleted = FALSE AND enabled = TRUE;

CREATE TABLE IF NOT EXISTS qms_custom_field_value (
    id BIGSERIAL PRIMARY KEY,

    record_type   VARCHAR(30) NOT NULL,
    record_id     BIGINT      NOT NULL,
    field_key     VARCHAR(80) NOT NULL,

    value_text    TEXT,                       -- canonical serialised value

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_cf_val_triple UNIQUE (record_type, record_id, field_key)
);

CREATE INDEX IF NOT EXISTS idx_cf_val_record
    ON qms_custom_field_value (record_type, record_id) WHERE is_deleted = FALSE;
