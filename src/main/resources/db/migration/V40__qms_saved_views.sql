-- Phase 2 Block #6: QMS saved views
--
-- A saved view is a named bundle of list-page filters for one module —
-- search string, status, "include disabled", etc. — that a user can
-- click to apply instead of rebuilding the filter every day.
--
-- Scope controls who can see it:
--   PRIVATE — only the owner_user_id
--   DEPT    — anyone in dept_id
--   GLOBAL  — every user (admin-created)
--
-- filters_json holds an opaque JSON blob — the frontend owns its
-- schema. is_default marks the single view auto-applied for the owner
-- when they open that module (uniqueness enforced at the app layer).

CREATE TABLE IF NOT EXISTS qms_saved_views (
    id              BIGSERIAL PRIMARY KEY,
    name            VARCHAR(100) NOT NULL,
    module_key      VARCHAR(30)  NOT NULL,     -- capa / deviation / incident / changeControl / marketComplaint
    scope           VARCHAR(10)  NOT NULL DEFAULT 'PRIVATE'
                                   CHECK (scope IN ('PRIVATE', 'DEPT', 'GLOBAL')),
    dept_id         BIGINT,                    -- required when scope = 'DEPT'
    owner_user_id   BIGINT       NOT NULL,
    filters_json    TEXT         NOT NULL DEFAULT '{}'
                                   CHECK (filters_json LIKE '{%}'),
    is_default      BOOLEAN      NOT NULL DEFAULT FALSE,

    -- BaseEntity shape
    created_at      TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMP    NOT NULL DEFAULT NOW(),
    created_by      VARCHAR(100),
    updated_by      VARCHAR(100),
    is_deleted      BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_qsv_owner_module
    ON qms_saved_views (owner_user_id, module_key)
 WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_qsv_dept_module
    ON qms_saved_views (dept_id, module_key)
 WHERE is_deleted = FALSE AND scope = 'DEPT';

CREATE INDEX IF NOT EXISTS idx_qsv_global_module
    ON qms_saved_views (module_key)
 WHERE is_deleted = FALSE AND scope = 'GLOBAL';

-- Owner may have at most one default per module. Enforced via a partial
-- unique index so toggling a default elsewhere is just a two-statement
-- update away.
CREATE UNIQUE INDEX IF NOT EXISTS uq_qsv_default_per_owner_module
    ON qms_saved_views (owner_user_id, module_key)
 WHERE is_deleted = FALSE AND is_default = TRUE;

COMMENT ON TABLE qms_saved_views IS
    'Named filter bundles for QMS list pages. Scope: PRIVATE (owner only), DEPT (same dept), GLOBAL (everyone).';
