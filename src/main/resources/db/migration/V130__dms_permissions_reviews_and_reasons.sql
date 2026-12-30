-- DMS permissions become real: the server checks each one (DmsAccess).
-- Until now DMS looked at fixed roles and ignored these ticks.

INSERT INTO permissions (name, display_name, module, description, is_deleted, created_at, created_by)
SELECT v.name, v.display_name, 'DMS', v.description, FALSE, NOW(), 'SYSTEM'
FROM (VALUES
    ('DMS_VIEW_ALL',         'View All Documents',        'See every document in every status, its history and its readers. Works on: all documents except Top Secret.'),
    ('DMS_PUBLISH',          'Make Documents Effective',  'Make an approved document effective, now or on a later date. Works on: approved documents.'),
    ('DMS_OBSOLETE',         'Mark Documents Obsolete',   'Retire an effective document, with a reason. Works on: documents you can open.'),
    ('DMS_REVIEW',           'Periodic Document Review',  'Record that a document was reviewed and needs no change. Works on: documents you own; all with View All Documents.'),
    ('DMS_ISSUE_COPY',       'Issue Document Copies',     'Issue stamped controlled, uncontrolled or display copies. Works on: effective PDF documents.'),
    ('DMS_ARCHIVE_DOWNLOAD', 'Download Old Versions',     'Download superseded, obsolete or withdrawn versions, with a reason. Works on: documents you can open.'),
    ('DMS_NUMBERING',        'Document Numbering',        'Set how document numbers are built for each type.')
) AS v(name, display_name, description)
ON CONFLICT (name) DO NOTHING;

UPDATE permissions p SET display_name = v.display_name, description = v.description, updated_at = NOW()
FROM (VALUES
    ('DMS_VIEW',        'View Documents',      'Open effective documents in the library. Works on: Public documents; Restricted ones of your department.'),
    ('DMS_DOWNLOAD',    'Download Documents',  'Download the file of a document you can open.'),
    ('DMS_UPLOAD',      'Upload Documents',    'Add documents and new versions. Edit, submit and withdraw your own.'),
    ('DMS_UPDATE',      'Update Documents',    'Edit, submit and withdraw anyone''s draft; change owner and approvers. Works on: documents you can open.'),
    ('DMS_APPROVE',     'Approve Documents',   'Approve a document or return it for changes. Works on: documents in review that someone else uploaded.'),
    ('DMS_DELETE',      'Delete Documents',    'Not used. Documents are never deleted.'),
    ('DMS_HARD_DELETE', 'Hard-delete Documents', 'Not used. Documents are never deleted.')
) AS v(name, display_name, description)
WHERE p.name = v.name;

-- Same people as before: the QA head and the super administrator do everything.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id
FROM (VALUES
    ('SUPER_ADMIN', 'DMS_VIEW,DMS_DOWNLOAD,DMS_UPLOAD,DMS_UPDATE,DMS_APPROVE,DMS_VIEW_ALL,DMS_PUBLISH,DMS_OBSOLETE,DMS_REVIEW,DMS_ISSUE_COPY,DMS_ARCHIVE_DOWNLOAD,DMS_NUMBERING'),
    ('QA_HEAD',     'DMS_VIEW,DMS_DOWNLOAD,DMS_UPLOAD,DMS_UPDATE,DMS_APPROVE,DMS_VIEW_ALL,DMS_PUBLISH,DMS_OBSOLETE,DMS_REVIEW,DMS_ISSUE_COPY,DMS_ARCHIVE_DOWNLOAD,DMS_NUMBERING'),
    ('ADMIN',       'DMS_NUMBERING'),
    ('HOD',         'DMS_REVIEW'),
    ('QA',          'DMS_REVIEW')
) AS d(role_name, codes)
JOIN roles r ON r.name = d.role_name
JOIN permissions p ON p.name = ANY (string_to_array(d.codes, ','))
ON CONFLICT DO NOTHING;

-- The system administrator role had these ticks, but they never worked. Take
-- them off so that nobody starts approving documents because of this change.
DELETE FROM role_permissions
WHERE role_id IN (SELECT id FROM roles WHERE name = 'ADMIN')
  AND permission_id IN (SELECT id FROM permissions WHERE name IN ('DMS_UPLOAD', 'DMS_UPDATE', 'DMS_APPROVE'));

-- Everyone who can open the DMS menu keeps the library and its downloads.
INSERT INTO role_permissions (role_id, permission_id)
SELECT DISTINCT rp.role_id, p.id
FROM role_permissions rp
JOIN permissions m ON m.id = rp.permission_id AND m.name = 'MOD_DMS'
JOIN permissions p ON p.name IN ('DMS_VIEW', 'DMS_DOWNLOAD')
ON CONFLICT DO NOTHING;

-- Who submitted it and why; why it was withdrawn or retired.
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS submitted_at       TIMESTAMP;
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS submitted_by_name  VARCHAR(150);
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS submission_comment VARCHAR(1000);
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS closing_reason     VARCHAR(1000);

-- Periodic reviews that ended in "no change needed".
CREATE TABLE IF NOT EXISTS dms_document_reviews (
    id               BIGSERIAL PRIMARY KEY,
    document_id      BIGINT       NOT NULL REFERENCES dms_documents (id),
    due_date         DATE,
    next_review_date DATE         NOT NULL,
    comments         VARCHAR(1000) NOT NULL,
    reviewed_by_id   BIGINT,
    reviewed_by_name VARCHAR(150) NOT NULL,
    reviewed_at      TIMESTAMP    NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_dms_review_doc ON dms_document_reviews (document_id);

INSERT INTO email_templates (code, display_name, subject, html_body, plain_body, variables, enabled, created_at, updated_at, is_deleted)
VALUES
  ('DOCUMENT_ACTION', 'Document needs you', '[{{appName}}] {{headline}}: {{documentNumber}}',
   '<p>Hi {{userName}},</p><p>{{message}}</p><ul><li><strong>Document:</strong> {{documentNumber}} v{{version}} — {{documentTitle}}</li><li><strong>Note:</strong> {{note}}</li></ul><p><a href="{{deepLink}}">Open the document</a></p><p>— {{appName}}</p>',
   E'Hi {{userName}},\n\n{{message}}\n\n  Document: {{documentNumber}} v{{version}} — {{documentTitle}}\n  Note:     {{note}}\n\nOpen: {{deepLink}}\n\n— {{appName}}',
   'appName,userName,headline,message,documentNumber,version,documentTitle,note,deepLink', TRUE, NOW(), NOW(), FALSE),
  ('DOCUMENT_STATUS', 'Document status changed', '[{{appName}}] {{headline}}: {{documentNumber}}',
   '<p>Hi {{userName}},</p><p>{{message}}</p><ul><li><strong>Document:</strong> {{documentNumber}} v{{version}} — {{documentTitle}}</li><li><strong>Note:</strong> {{note}}</li></ul><p><a href="{{deepLink}}">Open the document</a></p><p>— {{appName}}</p>',
   E'Hi {{userName}},\n\n{{message}}\n\n  Document: {{documentNumber}} v{{version}} — {{documentTitle}}\n  Note:     {{note}}\n\nOpen: {{deepLink}}\n\n— {{appName}}',
   'appName,userName,headline,message,documentNumber,version,documentTitle,note,deepLink', TRUE, NOW(), NOW(), FALSE)
ON CONFLICT (code) DO NOTHING;
