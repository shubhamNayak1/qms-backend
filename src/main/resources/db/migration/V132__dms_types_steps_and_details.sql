-- Document types become data: which details a type needs, its approval steps, their
-- deadlines, and how often its documents are reviewed.
CREATE TABLE IF NOT EXISTS dms_types (
    code            VARCHAR(30)  PRIMARY KEY,
    name            VARCHAR(100) NOT NULL,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    required_fields VARCHAR(300) NOT NULL DEFAULT '',
    review_step     BOOLEAN      NOT NULL DEFAULT FALSE,
    review_days     INTEGER      NOT NULL DEFAULT 5,
    approval_days   INTEGER      NOT NULL DEFAULT 5,
    review_months   INTEGER,
    updated_at      TIMESTAMP,
    updated_by      VARCHAR(150)
);
INSERT INTO dms_types (code, name) VALUES
    ('SOP', 'SOP – Standard Operating Procedure'), ('POLICY', 'Policy'), ('WORK_INSTRUCTION', 'Work Instruction'),
    ('FORM', 'Form / Template'), ('RECORD', 'Record'), ('SPECIFICATION', 'Specification'), ('PROTOCOL', 'Protocol'),
    ('REPORT', 'Report'), ('REGULATORY', 'Regulatory'), ('TRAINING_MATERIAL', 'Training Material'),
    ('RISK_ASSESSMENT', 'Risk Assessment'), ('OTHER', 'Other')
ON CONFLICT DO NOTHING;

ALTER TABLE dms_documents
    ADD COLUMN IF NOT EXISTS site               VARCHAR(150),
    ADD COLUMN IF NOT EXISTS process            VARCHAR(150),
    ADD COLUMN IF NOT EXISTS risk_level         VARCHAR(10),
    ADD COLUMN IF NOT EXISTS retention_category VARCHAR(100),
    ADD COLUMN IF NOT EXISTS paper_location     VARCHAR(300),
    ADD COLUMN IF NOT EXISTS step               VARCHAR(10),
    ADD COLUMN IF NOT EXISTS step_due_on        DATE,
    ADD COLUMN IF NOT EXISTS step_told_on       DATE;
-- A document kept on paper has a place instead of a file.
ALTER TABLE dms_documents
    ALTER COLUMN original_filename DROP NOT NULL,
    ALTER COLUMN storage_key       DROP NOT NULL,
    ALTER COLUMN mime_type         DROP NOT NULL,
    ALTER COLUMN file_size_bytes   DROP NOT NULL;

ALTER TABLE dms_document_approvals
    ADD COLUMN IF NOT EXISTS step            VARCHAR(10) NOT NULL DEFAULT 'APPROVAL',
    ADD COLUMN IF NOT EXISTS decided_by_id   BIGINT,
    ADD COLUMN IF NOT EXISTS decided_by_name VARCHAR(150);

ALTER TABLE qms_dms_doc_number_config
    ADD COLUMN IF NOT EXISTS with_department BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS with_site       BOOLEAN NOT NULL DEFAULT FALSE;

INSERT INTO permissions (name, display_name, module, description, is_deleted, created_at, created_by)
VALUES ('DMS_CHECK', 'Review Documents Before Approval', 'DMS',
        'First step for document types that need a review before approval: pass the document on, or return it.', FALSE, NOW(), 'SYSTEM')
ON CONFLICT (name) DO NOTHING;
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.name = 'DMS_CHECK'
WHERE r.name IN ('SUPER_ADMIN', 'QA_HEAD', 'HOD', 'REVIEWER')
ON CONFLICT DO NOTHING;
