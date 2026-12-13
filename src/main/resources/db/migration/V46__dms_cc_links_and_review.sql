-- Phase 2 Block #16 — DMS lifecycle depth.
--
-- 1. dms_documents.review_due_notified_at — marks a review-due reminder so
--    the scheduler fires it once per cycle instead of every morning.
--
-- 2. qms_cc_document_links — many-to-many between a Change Control record
--    and the Document(s) it updates. Lives next to the CC subtable so a
--    doc controller can see which CCs touched a given SOP.
--
-- Note: table is dms_documents (created by V4), not documents. The Document
-- JPA entity maps to @Table(name = "dms_documents"). The earlier version of
-- this migration used the bare name "documents" and never applied on Neon
-- (schema was still at V45), so fixing in place is safe.

ALTER TABLE dms_documents
    ADD COLUMN IF NOT EXISTS review_due_notified_at TIMESTAMP NULL;

CREATE INDEX IF NOT EXISTS idx_doc_review_due_pending
    ON dms_documents (review_date)
    WHERE review_date IS NOT NULL AND review_due_notified_at IS NULL;

CREATE TABLE IF NOT EXISTS qms_cc_document_links (
    id                BIGSERIAL PRIMARY KEY,
    change_control_id BIGINT NOT NULL,
    document_id       BIGINT NOT NULL,
    document_number   VARCHAR(80),
    document_title    VARCHAR(255),
    linked_by_id      BIGINT,
    linked_by_name    VARCHAR(160),
    linked_at         TIMESTAMP NOT NULL DEFAULT NOW(),

    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    created_by   BIGINT,
    updated_by   BIGINT,
    is_deleted   BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_cc_doc_link UNIQUE (change_control_id, document_id)
);

CREATE INDEX IF NOT EXISTS idx_ccdoc_cc  ON qms_cc_document_links (change_control_id);
CREATE INDEX IF NOT EXISTS idx_ccdoc_doc ON qms_cc_document_links (document_id);

COMMENT ON TABLE qms_cc_document_links IS
  'Many-to-many link between a Change Control record and the documents it updates (Block #16).';
