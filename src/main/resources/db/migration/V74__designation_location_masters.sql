-- Phase 4 Stage 4 / Block #1 — Designation + Location master tables, plus
-- reporting_manager_id on users. The existing `designation` text column on
-- users is kept for back-compat; migrations will backfill designation_id
-- from it in a later pass once the dropdowns are in use everywhere.

CREATE TABLE IF NOT EXISTS qms_designation (
    id           BIGSERIAL PRIMARY KEY,
    code         VARCHAR(40)  NOT NULL,
    title        VARCHAR(160) NOT NULL,
    rank_level   INTEGER,                           -- used by position gate
    description  TEXT,
    is_active    BOOLEAN NOT NULL DEFAULT TRUE,

    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    created_by   VARCHAR(100),
    updated_by   VARCHAR(100),
    is_deleted   BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_designation_code UNIQUE (code)
);
CREATE INDEX IF NOT EXISTS idx_designation_active ON qms_designation (is_active) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_location (
    id           BIGSERIAL PRIMARY KEY,
    site_id      BIGINT REFERENCES qms_site(id),
    code         VARCHAR(40)  NOT NULL,
    name         VARCHAR(160) NOT NULL,
    building     VARCHAR(80),
    floor        VARCHAR(40),
    room         VARCHAR(80),
    is_active    BOOLEAN NOT NULL DEFAULT TRUE,

    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    created_by   VARCHAR(100),
    updated_by   VARCHAR(100),
    is_deleted   BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_location_code UNIQUE (code)
);
CREATE INDEX IF NOT EXISTS idx_location_site ON qms_location (site_id) WHERE is_deleted = FALSE;

ALTER TABLE users
    ADD COLUMN IF NOT EXISTS designation_id       BIGINT REFERENCES qms_designation(id),
    ADD COLUMN IF NOT EXISTS location_id          BIGINT REFERENCES qms_location(id),
    ADD COLUMN IF NOT EXISTS reporting_manager_id BIGINT REFERENCES users(id);

CREATE INDEX IF NOT EXISTS idx_users_rep_mgr ON users (reporting_manager_id);
