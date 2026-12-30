-- Text inside files, for the search and for comparing versions.
CREATE TABLE IF NOT EXISTS dms_texts (
    document_id BIGINT PRIMARY KEY REFERENCES dms_documents (id),
    content     TEXT      NOT NULL,
    note        VARCHAR(300),
    taken_at    TIMESTAMP NOT NULL,
    words       TSVECTOR GENERATED ALWAYS AS (to_tsvector('simple', content)) STORED
);
CREATE INDEX IF NOT EXISTS idx_dms_text_words ON dms_texts USING GIN (words);

CREATE TABLE IF NOT EXISTS dms_favourites (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT      NOT NULL,
    doc_number VARCHAR(40) NOT NULL,
    active     BOOLEAN     NOT NULL,
    changed_at TIMESTAMP   NOT NULL,
    UNIQUE (user_id, doc_number)
);
CREATE TABLE IF NOT EXISTS dms_saved_searches (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT       NOT NULL,
    name       VARCHAR(100) NOT NULL,
    query      TEXT         NOT NULL,
    active     BOOLEAN      NOT NULL,
    changed_at TIMESTAMP    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_dms_saved_search ON dms_saved_searches (user_id) WHERE active;

-- How long closed documents are kept, the archive, and legal holds. Nothing is ever destroyed.
ALTER TABLE dms_types
    ADD COLUMN IF NOT EXISTS retention_years INTEGER,
    ADD COLUMN IF NOT EXISTS version_scheme  VARCHAR(10) NOT NULL DEFAULT 'DECIMAL';
ALTER TABLE dms_documents
    ADD COLUMN IF NOT EXISTS closed_on        DATE,
    ADD COLUMN IF NOT EXISTS retain_until     DATE,
    ADD COLUMN IF NOT EXISTS archived_at      TIMESTAMP,
    ADD COLUMN IF NOT EXISTS archived_by_name VARCHAR(150);
UPDATE dms_documents SET closed_on = COALESCE(obsoleted_at, updated_at, created_at)::date
 WHERE closed_on IS NULL AND status IN ('OBSOLETE', 'SUPERSEDED', 'WITHDRAWN');
CREATE TABLE IF NOT EXISTS dms_holds (
    id             BIGSERIAL PRIMARY KEY,
    doc_number     VARCHAR(40)   NOT NULL,
    reason         VARCHAR(1000) NOT NULL,
    placed_by_name VARCHAR(150)  NOT NULL,
    placed_at      TIMESTAMP     NOT NULL,
    lifted_by_name VARCHAR(150),
    lifted_at      TIMESTAMP,
    lift_reason    VARCHAR(1000)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_dms_hold ON dms_holds (doc_number) WHERE lifted_at IS NULL;

ALTER TABLE dms_settings
    ADD COLUMN IF NOT EXISTS stamp_position VARCHAR(10) NOT NULL DEFAULT 'DIAGONAL',
    ADD COLUMN IF NOT EXISTS stamp_size     VARCHAR(10) NOT NULL DEFAULT 'LARGE',
    ADD COLUMN IF NOT EXISTS stamp_strength INTEGER     NOT NULL DEFAULT 20,
    ADD COLUMN IF NOT EXISTS stamp_logo     TEXT;

CREATE TABLE IF NOT EXISTS dms_templates (
    id              BIGSERIAL PRIMARY KEY,
    name            VARCHAR(150) NOT NULL,
    category        VARCHAR(30),
    file_name       VARCHAR(255) NOT NULL,
    mime_type       VARCHAR(150) NOT NULL,
    storage_key     VARCHAR(500) NOT NULL,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by_name VARCHAR(150) NOT NULL,
    created_at      TIMESTAMP    NOT NULL
);

INSERT INTO permissions (name, display_name, module, description, is_deleted, created_at, created_by) VALUES
    ('DMS_RETENTION', 'Archive and Legal Hold', 'DMS', 'Move closed documents to the archive and back, and place or lift a legal hold.', FALSE, NOW(), 'SYSTEM')
ON CONFLICT (name) DO NOTHING;
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.name = 'DMS_RETENTION'
WHERE r.name IN ('SUPER_ADMIN', 'QA_HEAD')
ON CONFLICT DO NOTHING;
