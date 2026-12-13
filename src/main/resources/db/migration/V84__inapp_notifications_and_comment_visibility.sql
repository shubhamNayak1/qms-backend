-- Phase 4 Stage 6C — In-app notifications + comment visibility.
--
-- Two separate concerns, one migration.
--
-- 1. qms_inapp_notification
--    A row per in-app event per recipient. Written by the backend any
--    time QmsRecordNotifier.fireStatusChange runs, or any time a
--    comment mentions a user, so the frontend can render a bell-
--    badge count and a pop-up modal on login without hitting the
--    outbound email audit trail.
--
--    severity drives UI chrome (icon colour / modal-vs-badge). One
--    enum rather than two columns because the UI's rule table is
--    tiny.
--
--    read_at is the single "has the user acknowledged it" column —
--    NULL means unread, timestamp means read. Delete is soft, in
--    line with every other audit-grade table.
--
-- 2. qms_record_comments.visibility
--    INTERNAL rows are visible only to users with QA roles (QA_MANAGER
--    / QA_HEAD / SUPER_ADMIN); EXTERNAL rows are visible to everyone
--    who can read the record. Existing rows default to EXTERNAL so no
--    comment suddenly disappears.
--    No new table — the enforcement is a filter in the comment service.


CREATE TABLE IF NOT EXISTS qms_inapp_notification (
    id                BIGSERIAL PRIMARY KEY,

    recipient_user_id BIGINT       NOT NULL REFERENCES users(id),
    event_code        VARCHAR(80)  NOT NULL,
    severity          VARCHAR(10)  NOT NULL DEFAULT 'INFO'
        CHECK (severity IN ('INFO', 'WARN', 'CRITICAL')),

    record_type       VARCHAR(40),
    record_id         BIGINT,
    record_number     VARCHAR(30),

    title             VARCHAR(255) NOT NULL,
    body              TEXT,
    url               VARCHAR(500),

    read_at           TIMESTAMP,

    created_at        TIMESTAMP,
    updated_at        TIMESTAMP,
    created_by        VARCHAR(100),
    updated_by        VARCHAR(100),
    is_deleted        BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_inapp_recipient_unread
    ON qms_inapp_notification (recipient_user_id, read_at NULLS FIRST, created_at DESC)
    WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_inapp_record
    ON qms_inapp_notification (record_type, record_id)
    WHERE is_deleted = FALSE;


ALTER TABLE qms_record_comments
    ADD COLUMN IF NOT EXISTS visibility VARCHAR(10) NOT NULL DEFAULT 'EXTERNAL'
        CHECK (visibility IN ('INTERNAL', 'EXTERNAL'));

CREATE INDEX IF NOT EXISTS idx_record_comments_visibility
    ON qms_record_comments (record_type, record_id, visibility)
    WHERE is_deleted = FALSE;
