-- Phase 4 Stage 8M — email digest.
--
-- Two new concepts:
--
-- 1. qms_user_digest_pref — per-user frequency preference.
--      IMMEDIATE (default) = send on event, today's behaviour.
--      DAILY                = queue, flush once a day (08:00 Asia/Kolkata).
--      WEEKLY               = queue, flush once a week (MON 08:00 Asia/Kolkata).
--    A user with no row is treated as IMMEDIATE so the live stream is
--    unchanged for existing accounts.
--
-- 2. qms_email_digest_queue — one row per deferred notification. The
--    scheduler drains sent_at IS NULL rows for its cadence's users
--    into a single composite email per user, then stamps sent_at.
--    If the composite send fails, sent_at stays NULL and the next
--    run retries.

CREATE TABLE IF NOT EXISTS qms_user_digest_pref (
    user_id   BIGINT       PRIMARY KEY,
    frequency VARCHAR(20)  NOT NULL DEFAULT 'IMMEDIATE'
               CHECK (frequency IN ('IMMEDIATE','DAILY','WEEKLY')),
    updated_at TIMESTAMP
);

COMMENT ON TABLE qms_user_digest_pref IS
    'Phase 4 Stage 8M — per-user digest cadence; absence = IMMEDIATE';

CREATE TABLE IF NOT EXISTS qms_email_digest_queue (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT      NOT NULL,
    recipient_email VARCHAR(255) NOT NULL,
    template_code   VARCHAR(80) NOT NULL,
    subject         VARCHAR(255) NOT NULL,
    html_body       TEXT         NOT NULL,
    plain_body      TEXT,
    queued_at       TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    sent_at         TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_digest_pending_user
    ON qms_email_digest_queue (user_id) WHERE sent_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_digest_queued_at
    ON qms_email_digest_queue (queued_at);

COMMENT ON TABLE qms_email_digest_queue IS
    'Phase 4 Stage 8M — buffered notifications awaiting digest flush';
