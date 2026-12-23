-- Form settings of a workflow version: which fields a step shows and which it
-- requires. No row = the field keeps its normal setting. Rows are never
-- deleted; a version's settings change only while it is a draft.
CREATE TABLE qms_workflow_field_rule (
    id             BIGSERIAL PRIMARY KEY,
    definition_id  BIGINT       NOT NULL REFERENCES qms_workflow_definition(id),
    status         VARCHAR(40)  NOT NULL,
    field_key      VARCHAR(80)  NOT NULL,
    visible        BOOLEAN      NOT NULL DEFAULT TRUE,
    required       BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    created_by     VARCHAR(100),
    updated_by     VARCHAR(100),
    is_deleted     BOOLEAN      NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_wf_field_rule UNIQUE (definition_id, status, field_key),
    CONSTRAINT ck_wf_field_rule CHECK (visible OR NOT required)
);
