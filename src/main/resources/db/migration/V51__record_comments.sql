-- Phase 2 Block #26 — record-level comments and @mentions.
--
-- Scoped to a (record_type, record_id) pair so one table backs every
-- QMS record type. Replies use parent_id. Mentions are a resolved
-- array of user ids captured server-side at post time so an admin can
-- rename a user later without breaking the audit view.

CREATE TABLE IF NOT EXISTS qms_record_comments (
    id            BIGSERIAL PRIMARY KEY,
    record_type   VARCHAR(40)  NOT NULL,
    record_id     BIGINT       NOT NULL,
    parent_id     BIGINT       NULL,

    author_id     BIGINT       NOT NULL,
    author_name   VARCHAR(160) NULL,

    html_body     TEXT         NOT NULL,
    plain_body    TEXT         NOT NULL,
    mentions_json TEXT         NULL,              -- JSON array of userIds

    posted_at     TIMESTAMP    NOT NULL DEFAULT NOW(),
    edited_at     TIMESTAMP    NULL,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_record_comments_record
    ON qms_record_comments (record_type, record_id, posted_at DESC);

CREATE INDEX IF NOT EXISTS idx_record_comments_parent
    ON qms_record_comments (parent_id);
