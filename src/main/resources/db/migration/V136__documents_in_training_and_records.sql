-- A person can be trained in the same course again. Only one open training per person and course.
ALTER TABLE lms_enrollments DROP CONSTRAINT IF EXISTS uk_enrollment_user_program;
CREATE UNIQUE INDEX IF NOT EXISTS uq_open_enrollment ON lms_enrollments (user_id, program_id)
    WHERE is_deleted = FALSE AND status IN ('ENROLLED', 'ALLOCATED', 'IN_PROGRESS', 'PENDING_REVIEW', 'PENDING_HR_REVIEW', 'PENDING_QA_APPROVAL');

-- Documents that belong to a QMS record: the SOP a deviation departed from, the one a CAPA changes.
CREATE TABLE IF NOT EXISTS qms_record_documents (
    id            BIGSERIAL PRIMARY KEY,
    record_type   VARCHAR(30)  NOT NULL,
    record_id     BIGINT       NOT NULL,
    record_number VARCHAR(50),
    doc_number    VARCHAR(40)  NOT NULL,
    document_id   BIGINT       NOT NULL,
    version       VARCHAR(10)  NOT NULL,
    added_by_name VARCHAR(160) NOT NULL,
    added_at      TIMESTAMP    NOT NULL,
    ended_by_name VARCHAR(160),
    ended_at      TIMESTAMP,
    end_reason    VARCHAR(500)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_record_document ON qms_record_documents (record_type, record_id, doc_number) WHERE ended_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_record_document_number ON qms_record_documents (doc_number) WHERE ended_at IS NULL;

INSERT INTO qms_record_documents (record_type, record_id, record_number, doc_number, document_id, version, added_by_name, added_at)
SELECT DISTINCT ON (l.change_control_id, d.doc_number) 'CHANGE_CONTROL', l.change_control_id, c.record_number, d.doc_number, d.id, d.version, COALESCE(l.linked_by_name, 'SYSTEM'), l.linked_at
  FROM qms_cc_document_links l JOIN dms_documents d ON d.id = l.document_id JOIN qms_change_control c ON c.id = l.change_control_id
 WHERE l.is_deleted = FALSE ORDER BY l.change_control_id, d.doc_number, l.linked_at DESC;
