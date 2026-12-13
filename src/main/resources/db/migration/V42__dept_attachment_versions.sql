-- Phase 2 Block #8: dept-attachment versioning
--
-- qms_department_attachments.attachment_ref is "last write wins" — when a
-- dept re-uploads after rejection the old ref is clobbered. Auditors
-- occasionally need to see the full trail. This child table captures
-- each upload as a version row BEFORE the parent gets overwritten;
-- latest version always matches the parent's current attachment_ref, so
-- reads stay single-query.

CREATE TABLE IF NOT EXISTS qms_attachment_versions (
    id                BIGSERIAL PRIMARY KEY,
    attachment_row_id BIGINT      NOT NULL
        REFERENCES qms_department_attachments(id) ON DELETE CASCADE,
    version_no        INT         NOT NULL,         -- 1, 2, 3, ...
    attachment_ref    VARCHAR(255) NOT NULL,
    attachment_note   TEXT,
    uploaded_by_id    BIGINT,
    uploaded_by_name  VARCHAR(150),
    uploaded_at       TIMESTAMP   NOT NULL DEFAULT NOW(),

    created_at        TIMESTAMP   NOT NULL DEFAULT NOW(),
    updated_at        TIMESTAMP   NOT NULL DEFAULT NOW(),
    created_by        VARCHAR(100),
    updated_by        VARCHAR(100),
    is_deleted        BOOLEAN     NOT NULL DEFAULT FALSE,

    UNIQUE (attachment_row_id, version_no)
);

CREATE INDEX IF NOT EXISTS idx_qav_row
    ON qms_attachment_versions (attachment_row_id)
 WHERE is_deleted = FALSE;

COMMENT ON TABLE qms_attachment_versions IS
    'Audit-grade history of dept-attachment uploads. One row per upload event; latest version mirrors the parent dept-attachment row.';
