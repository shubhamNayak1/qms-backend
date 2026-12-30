-- Change requests: category, urgency, files, questions, deferral and the history of the decision.
ALTER TABLE dms_change_requests
    ADD COLUMN IF NOT EXISTS category       VARCHAR(20),
    ADD COLUMN IF NOT EXISTS urgent         BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS deferred_until DATE;

CREATE TABLE IF NOT EXISTS dms_change_events (
    id         BIGSERIAL PRIMARY KEY,
    request_id BIGINT       NOT NULL REFERENCES dms_change_requests (id),
    action     VARCHAR(20)  NOT NULL,
    note       VARCHAR(2000),
    by_id      BIGINT,
    by_name    VARCHAR(150) NOT NULL,
    at         TIMESTAMP    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_dms_change_event ON dms_change_events (request_id);

CREATE TABLE IF NOT EXISTS dms_change_files (
    id            BIGSERIAL PRIMARY KEY,
    request_id    BIGINT       NOT NULL REFERENCES dms_change_requests (id),
    name          VARCHAR(300) NOT NULL,
    storage_key   VARCHAR(500) NOT NULL,
    mime_type     VARCHAR(150) NOT NULL,
    size_bytes    BIGINT       NOT NULL,
    checksum      VARCHAR(64)  NOT NULL,
    added_by_name VARCHAR(150) NOT NULL,
    added_at      TIMESTAMP    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_dms_change_file ON dms_change_files (request_id);

-- A document whose related document changed: its owner checks whether it must change, too.
CREATE TABLE IF NOT EXISTS dms_relation_checks (
    id              BIGSERIAL PRIMARY KEY,
    relation_id     BIGINT       NOT NULL REFERENCES dms_relations (id),
    doc_number      VARCHAR(40)  NOT NULL,
    other_number    VARCHAR(40)  NOT NULL,
    what            VARCHAR(500) NOT NULL,
    since           TIMESTAMP    NOT NULL,
    change_needed   BOOLEAN,
    note            VARCHAR(1000),
    checked_by_name VARCHAR(150),
    checked_at      TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_dms_relation_check_doc ON dms_relation_checks (doc_number);

-- How many people must approve, and whether they do so one after another.
ALTER TABLE dms_types
    ADD COLUMN IF NOT EXISTS approvers_needed INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN IF NOT EXISTS in_order         BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS approvers_needed INTEGER;
ALTER TABLE dms_document_approvals ADD COLUMN IF NOT EXISTS sequence_no INTEGER;

-- Receipts say who had the copy at that step; certified true copies keep their statement.
ALTER TABLE dms_copy_events ADD COLUMN IF NOT EXISTS place VARCHAR(500);
ALTER TABLE dms_copies
    ADD COLUMN IF NOT EXISTS statement       VARCHAR(500),
    ADD COLUMN IF NOT EXISTS source_checksum VARCHAR(64);

-- Sign-off of an audit trail review. Rows are only ever added.
CREATE TABLE IF NOT EXISTS audit_trail_reviews (
    id                BIGSERIAL PRIMARY KEY,
    from_date         DATE          NOT NULL,
    to_date           DATE          NOT NULL,
    module            VARCHAR(50),
    action            VARCHAR(50),
    username          VARCHAR(100),
    entries           BIGINT        NOT NULL,
    failed_entries    BIGINT        NOT NULL,
    last_entry_id     BIGINT,
    result            VARCHAR(20)   NOT NULL,
    remark            VARCHAR(2000) NOT NULL,
    reviewed_by_id    BIGINT        NOT NULL,
    reviewed_by_name  VARCHAR(150)  NOT NULL,
    reviewed_at       TIMESTAMP     NOT NULL
);

INSERT INTO permissions (name, display_name, module, description, is_deleted, created_at, created_by) VALUES
    ('DMS_CERTIFY', 'Certify True Copies', 'DMS', 'Compare a copy with the original and issue it as a certified true copy. Needs Manage Document Copies, too.', FALSE, NOW(), 'SYSTEM'),
    ('AUDIT_REVIEW', 'Sign Off Audit Trail Reviews', 'AUDIT', 'Sign that the audit trail of a period was reviewed.', FALSE, NOW(), 'SYSTEM')
ON CONFLICT (name) DO NOTHING;
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.name IN ('DMS_CERTIFY', 'AUDIT_REVIEW')
WHERE r.name IN ('SUPER_ADMIN', 'QA_HEAD')
ON CONFLICT DO NOTHING;
