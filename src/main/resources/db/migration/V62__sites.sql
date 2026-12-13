-- Phase 3 Block #12 — multi-site partitioning.
--
-- qms_site                  manufacturing / laboratory / HQ site registry.
-- users.primary_site_id     every user is based at exactly one site.
-- user_sites                  users who report across sites (MULTI_SITE_ROLE).
--
-- Every QMS record table gets a nullable site_id column. Existing
-- rows stay NULL and are treated as the default site.

CREATE TABLE IF NOT EXISTS qms_site (
    id BIGSERIAL PRIMARY KEY,
    site_code    VARCHAR(20) NOT NULL UNIQUE,
    name         VARCHAR(160) NOT NULL,
    address      VARCHAR(400),
    country      VARCHAR(80),
    timezone     VARCHAR(80),
    is_default   BOOLEAN NOT NULL DEFAULT FALSE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX IF NOT EXISTS uq_site_default_one
    ON qms_site ((TRUE))
    WHERE is_default = TRUE AND is_deleted = FALSE;

INSERT INTO qms_site (site_code, name, country, timezone, is_default, created_at)
SELECT 'PRIMARY', 'Primary Site', 'IN', 'Asia/Kolkata', TRUE, NOW()
WHERE NOT EXISTS (SELECT 1 FROM qms_site WHERE site_code = 'PRIMARY');

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS primary_site_id BIGINT REFERENCES qms_site(id);

-- Cross-site reporting roles — a user may read records from multiple
-- sites without being the author at each one.
CREATE TABLE IF NOT EXISTS user_sites (
    id BIGSERIAL PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(id),
    site_id BIGINT NOT NULL REFERENCES qms_site(id),
    scope   VARCHAR(20) NOT NULL DEFAULT 'READ'
        CHECK (scope IN ('READ','WRITE','APPROVE')),
    created_at TIMESTAMP,
    is_deleted BOOLEAN NOT NULL DEFAULT FALSE,
    CONSTRAINT uq_user_site UNIQUE (user_id, site_id)
);

-- site_id on every QMS record table. Nullable so existing rows survive.
DO $$
DECLARE
    tbl TEXT;
    tables TEXT[] := ARRAY[
        'qms_capa','qms_deviation','qms_incident','qms_change_control',
        'qms_market_complaint','qms_audit_schedule','qms_oos','qms_oot_rule',
        'qms_oot_signal','qms_risk','qms_apr','qms_recall','qms_supplier',
        'qms_equipment'
    ];
BEGIN
    FOREACH tbl IN ARRAY tables LOOP
        EXECUTE format('ALTER TABLE %I ADD COLUMN IF NOT EXISTS site_id BIGINT REFERENCES qms_site(id)', tbl);
        EXECUTE format('CREATE INDEX IF NOT EXISTS idx_%s_site ON %I (site_id) WHERE is_deleted = FALSE', tbl, tbl);
    END LOOP;
END $$;
