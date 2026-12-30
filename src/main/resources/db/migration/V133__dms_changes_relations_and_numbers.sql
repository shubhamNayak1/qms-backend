-- Document change requests with impact, relations, external documents,
-- number register, temporary instructions and emergency release.

CREATE TABLE IF NOT EXISTS dms_change_requests (
    id                BIGSERIAL PRIMARY KEY,
    number            VARCHAR(30)   NOT NULL UNIQUE,
    kind              VARCHAR(10)   NOT NULL,
    status            VARCHAR(10)   NOT NULL,
    doc_number        VARCHAR(40),
    title             VARCHAR(300)  NOT NULL,
    reason            VARCHAR(2000) NOT NULL,
    wanted_by         DATE,
    document_id       BIGINT REFERENCES dms_documents (id),
    requested_by_id   BIGINT        NOT NULL,
    requested_by_name VARCHAR(150)  NOT NULL,
    requested_at      TIMESTAMP     NOT NULL,
    decided_by_id     BIGINT,
    decided_by_name   VARCHAR(150),
    decided_at        TIMESTAMP,
    decision_note     VARCHAR(1000),
    closed_by_name    VARCHAR(150),
    closed_at         TIMESTAMP,
    closing_note      VARCHAR(1000)
);
CREATE INDEX IF NOT EXISTS idx_dms_change_status ON dms_change_requests (status);
CREATE INDEX IF NOT EXISTS idx_dms_change_doc    ON dms_change_requests (doc_number);

-- Impact assessment: one row per area, with the action it needs.
CREATE TABLE IF NOT EXISTS dms_change_items (
    id               BIGSERIAL PRIMARY KEY,
    request_id       BIGINT       NOT NULL REFERENCES dms_change_requests (id),
    area             VARCHAR(150) NOT NULL,
    affected         BOOLEAN,
    action           VARCHAR(500),
    responsible_id   BIGINT,
    responsible_name VARCHAR(150),
    due_on           DATE,
    done_at          TIMESTAMP,
    done_by_name     VARCHAR(150),
    done_note        VARCHAR(500)
);
CREATE INDEX IF NOT EXISTS idx_dms_change_item ON dms_change_items (request_id);

-- Relations hold for every version, so they go by document number.
CREATE TABLE IF NOT EXISTS dms_relations (
    id             BIGSERIAL PRIMARY KEY,
    doc_number     VARCHAR(40)  NOT NULL,
    kind           VARCHAR(20)  NOT NULL,
    other_number   VARCHAR(40)  NOT NULL,
    added_by_name  VARCHAR(150) NOT NULL,
    added_at       TIMESTAMP    NOT NULL,
    ended_by_name  VARCHAR(150),
    ended_at       TIMESTAMP,
    end_reason     VARCHAR(1000)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_dms_relation ON dms_relations (doc_number, kind, other_number) WHERE ended_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_dms_relation_other ON dms_relations (other_number);

CREATE TABLE IF NOT EXISTS dms_numbers (
    number           VARCHAR(40) PRIMARY KEY,
    category         VARCHAR(30)   NOT NULL,
    status           VARCHAR(10)   NOT NULL,
    purpose          VARCHAR(300)  NOT NULL,
    reserved_by_id   BIGINT        NOT NULL,
    reserved_by_name VARCHAR(150)  NOT NULL,
    reserved_at      TIMESTAMP     NOT NULL,
    closed_by_name   VARCHAR(150),
    closed_at        TIMESTAMP,
    cancel_reason    VARCHAR(1000)
);

ALTER TABLE dms_types
    ADD COLUMN IF NOT EXISTS external       BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS change_request BOOLEAN NOT NULL DEFAULT FALSE;
INSERT INTO dms_types (code, name, external, review_months)
VALUES ('EXTERNAL', 'External document (standard, guideline, supplier manual)', TRUE, 12)
ON CONFLICT DO NOTHING;

ALTER TABLE dms_documents
    ADD COLUMN IF NOT EXISTS publisher              VARCHAR(150),
    ADD COLUMN IF NOT EXISTS edition                VARCHAR(100),
    ADD COLUMN IF NOT EXISTS source_link            VARCHAR(500),
    ADD COLUMN IF NOT EXISTS temporary              BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS emergency_reason       VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS emergency_by_id        BIGINT,
    ADD COLUMN IF NOT EXISTS emergency_by_name      VARCHAR(150),
    ADD COLUMN IF NOT EXISTS emergency_check_by     DATE,
    ADD COLUMN IF NOT EXISTS emergency_checked_at   TIMESTAMP,
    ADD COLUMN IF NOT EXISTS emergency_checked_name VARCHAR(150);

ALTER TABLE dms_document_reviews
    ADD COLUMN IF NOT EXISTS outcome VARCHAR(10) NOT NULL DEFAULT 'NO_CHANGE';

INSERT INTO permissions (name, display_name, module, description, is_deleted, created_at, created_by) VALUES
    ('DMS_CHANGE', 'Decide Document Changes', 'DMS', 'Accept or decline requests to create or change a document, and follow their actions.', FALSE, NOW(), 'SYSTEM'),
    ('DMS_EMERGENCY', 'Emergency Release', 'DMS', 'Make a document effective before it is approved. The approval follows within a few days.', FALSE, NOW(), 'SYSTEM')
ON CONFLICT (name) DO NOTHING;
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.name IN ('DMS_CHANGE', 'DMS_EMERGENCY')
WHERE r.name IN ('SUPER_ADMIN', 'QA_HEAD')
ON CONFLICT DO NOTHING;
