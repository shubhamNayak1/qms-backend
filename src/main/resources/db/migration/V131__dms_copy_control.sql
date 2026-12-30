-- Copy control: every issued copy has its own number, place, keeper and history.

CREATE TABLE IF NOT EXISTS dms_copies (
    id              BIGSERIAL PRIMARY KEY,
    copy_number     VARCHAR(80)  NOT NULL UNIQUE,
    sequence_no     INTEGER      NOT NULL,
    check_code      VARCHAR(32)  NOT NULL UNIQUE,
    document_id     BIGINT       NOT NULL REFERENCES dms_documents (id),
    doc_number      VARCHAR(40)  NOT NULL,
    version         VARCHAR(10)  NOT NULL,
    type            VARCHAR(20)  NOT NULL,
    medium          VARCHAR(20)  NOT NULL,
    status          VARCHAR(20)  NOT NULL,
    custodian_id    BIGINT,
    custodian_name  VARCHAR(150),
    department      VARCHAR(150),
    location        VARCHAR(150),
    reason          VARCHAR(1000),
    expires_on      DATE,
    issued_by_id    BIGINT,
    issued_by_name  VARCHAR(150) NOT NULL,
    issued_at       TIMESTAMP    NOT NULL,
    received_at     TIMESTAMP,
    recalled_at     TIMESTAMP,
    recall_reason   VARCHAR(1000),
    return_by       DATE,
    closed_at       TIMESTAMP,
    closed_by_name  VARCHAR(150),
    closing_note    VARCHAR(1000),
    replaces_id     BIGINT REFERENCES dms_copies (id),
    UNIQUE (doc_number, type, sequence_no)
);
CREATE INDEX IF NOT EXISTS idx_dms_copy_doc       ON dms_copies (document_id);
CREATE INDEX IF NOT EXISTS idx_dms_copy_custodian ON dms_copies (custodian_id);
CREATE INDEX IF NOT EXISTS idx_dms_copy_status    ON dms_copies (status);

CREATE TABLE IF NOT EXISTS dms_copy_events (
    id        BIGSERIAL PRIMARY KEY,
    copy_id   BIGINT        NOT NULL REFERENCES dms_copies (id),
    action    VARCHAR(20)   NOT NULL,
    note      VARCHAR(2000),
    by_id     BIGINT,
    by_name   VARCHAR(150)  NOT NULL,
    at        TIMESTAMP     NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_dms_copy_event ON dms_copy_events (copy_id);

CREATE TABLE IF NOT EXISTS dms_copy_requests (
    id                BIGSERIAL PRIMARY KEY,
    document_id       BIGINT        NOT NULL REFERENCES dms_documents (id),
    quantity          INTEGER       NOT NULL,
    department        VARCHAR(150),
    location          VARCHAR(150),
    reason            VARCHAR(1000) NOT NULL,
    status            VARCHAR(20)   NOT NULL,
    requested_by_id   BIGINT        NOT NULL,
    requested_by_name VARCHAR(150)  NOT NULL,
    requested_at      TIMESTAMP     NOT NULL,
    decided_by_name   VARCHAR(150),
    decided_at        TIMESTAMP,
    decision_note     VARCHAR(1000)
);
CREATE INDEX IF NOT EXISTS idx_dms_copy_request_status ON dms_copy_requests (status);

-- One row of DMS settings.
CREATE TABLE IF NOT EXISTS dms_settings (
    id                       BIGINT PRIMARY KEY CHECK (id = 1),
    no_download_categories   VARCHAR(1000) NOT NULL DEFAULT '',
    no_download_levels       VARCHAR(200)  NOT NULL DEFAULT '',
    copy_return_days         INTEGER       NOT NULL DEFAULT 7,
    updated_at               TIMESTAMP,
    updated_by               VARCHAR(150)
);
INSERT INTO dms_settings (id) VALUES (1) ON CONFLICT DO NOTHING;

-- What was handed out: ORIGINAL, MARKED, VIEW or COPY (until now a tag in user_agent).
ALTER TABLE dms_download_logs ADD COLUMN IF NOT EXISTS kind VARCHAR(20) NOT NULL DEFAULT 'ORIGINAL';
UPDATE dms_download_logs SET kind = 'COPY' WHERE user_agent LIKE '[COPY=%';

-- Copies issued before the register existed. Uncontrolled ones were plain downloads.
WITH old AS (
    SELECT l.*, SUBSTRING(l.user_agent FROM '^\[COPY=([A-Z]+)') AS copy_type,
           NULLIF(SUBSTRING(l.user_agent FROM '^\[COPY=[A-Z]+; RECIPIENT=([^\]]*)\]'), '') AS recipient,
           d.status AS doc_status
    FROM dms_download_logs l JOIN dms_documents d ON d.id = l.document_id
    WHERE l.kind = 'COPY'
), numbered AS (
    SELECT o.*, ROW_NUMBER() OVER (PARTITION BY doc_number, copy_type ORDER BY id) AS n
    FROM old o WHERE copy_type IN ('CONTROLLED', 'DISPLAY')
)
INSERT INTO dms_copies (copy_number, sequence_no, check_code, document_id, doc_number, version, type, medium, status,
                        custodian_name, reason, issued_by_id, issued_by_name, issued_at, recalled_at, recall_reason, return_by)
SELECT doc_number || CASE copy_type WHEN 'CONTROLLED' THEN '/CC-' ELSE '/DC-' END || LPAD(n::text, GREATEST(3, LENGTH(n::text)), '0'),
       n, SUBSTRING(MD5(id::text || random()::text || clock_timestamp()::text) FOR 20), document_id, doc_number, version, copy_type, 'PRINTED',
       CASE WHEN doc_status = 'EFFECTIVE' THEN 'ISSUED' ELSE 'RECALLED' END,
       recipient, 'Issued before the copy register', user_id, COALESCE(username, 'SYSTEM'), downloaded_at,
       CASE WHEN doc_status <> 'EFFECTIVE' THEN NOW() END,
       CASE WHEN doc_status <> 'EFFECTIVE' THEN 'This version is no longer effective' END,
       CASE WHEN doc_status <> 'EFFECTIVE' THEN CURRENT_DATE + 7 END
FROM numbered;
INSERT INTO dms_copy_events (copy_id, action, note, by_id, by_name, at)
SELECT id, 'ISSUED', reason, issued_by_id, issued_by_name, issued_at FROM dms_copies;

INSERT INTO permissions (name, display_name, module, description, is_deleted, created_at, created_by)
SELECT v.name, v.display_name, 'DMS', v.description, FALSE, NOW(), 'SYSTEM'
FROM (VALUES
    ('DMS_DOWNLOAD_ORIGINAL', 'Download Original Files', 'Download effective documents without the UNCONTROLLED COPY mark. Everyone else gets the marked file.'),
    ('DMS_SETTINGS',          'Document Settings',       'Choose which documents may be downloaded and how long the return of a copy may take.')
) AS v(name, display_name, description)
ON CONFLICT (name) DO NOTHING;
UPDATE permissions SET display_name = 'Manage Document Copies', updated_at = NOW(),
       description = 'Issue, replace, transfer, recall and close copies, and see the copy register. Works on: effective PDF documents you can open.'
WHERE name = 'DMS_ISSUE_COPY';
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM (VALUES ('SUPER_ADMIN', 'DMS_DOWNLOAD_ORIGINAL,DMS_SETTINGS'), ('QA_HEAD', 'DMS_DOWNLOAD_ORIGINAL,DMS_SETTINGS'), ('ADMIN', 'DMS_SETTINGS')) AS d(role_name, codes)
JOIN roles r ON r.name = d.role_name
JOIN permissions p ON p.name = ANY (string_to_array(d.codes, ','))
ON CONFLICT DO NOTHING;
