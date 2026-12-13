-- Phase 4 Stage 1B — Feature-flag framework.
--
-- qms_feature_flag   key UNIQUE, enabled (hard switch), targets
--                    (JSON arrays of user ids + role names +
--                    site ids to narrow the enabled set).
-- qms_feature_flag_change   append-only audit — every flip is
--                    recorded for the regulatory-trail.

CREATE TABLE IF NOT EXISTS qms_feature_flag (
    id BIGSERIAL PRIMARY KEY,

    flag_key      VARCHAR(80)  NOT NULL UNIQUE,
    label         VARCHAR(160) NOT NULL,
    description   TEXT,

    enabled       BOOLEAN NOT NULL DEFAULT FALSE,

    rollout_strategy VARCHAR(20) NOT NULL DEFAULT 'GLOBAL'
        CHECK (rollout_strategy IN ('GLOBAL','TARGETED','PERCENTAGE')),

    rollout_percent INTEGER CHECK (rollout_percent IS NULL OR (rollout_percent >= 0 AND rollout_percent <= 100)),

    target_user_ids_json TEXT,     -- JSON array of user ids (narrows when TARGETED)
    target_role_names_json TEXT,   -- JSON array of role names
    target_site_ids_json   TEXT,   -- JSON array of site ids

    environment_scope VARCHAR(40) DEFAULT 'ALL',   -- ALL / DEV / STAGING / PROD

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_feat_flag_key ON qms_feature_flag (flag_key) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_feature_flag_change (
    id BIGSERIAL PRIMARY KEY,
    flag_id       BIGINT NOT NULL REFERENCES qms_feature_flag(id),
    changed_at    TIMESTAMP NOT NULL,
    changed_by_id BIGINT,
    changed_by_name VARCHAR(150),
    before_json   TEXT,
    after_json    TEXT,
    reason        VARCHAR(400),

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_feat_flag_change_flag
    ON qms_feature_flag_change (flag_id, changed_at DESC)
    WHERE is_deleted = FALSE;
