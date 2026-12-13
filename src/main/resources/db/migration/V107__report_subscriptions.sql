-- Phase 4 Stage 10D — Report subscriptions.
--
-- Users pick a report (QMS log, QMS summary, Management Review) and a
-- cadence (DAILY / WEEKLY / MONTHLY). A scheduler runs at 08:00
-- Asia/Kolkata every day, generates the blob for every subscription
-- whose next_due_at has arrived, writes a run row with the payload,
-- and emails the user a link.
--
-- Payload is stored inline so an on-prem deploy without S3 still works
-- (same pattern as Stage 10B's qms_management_review_blob). The run
-- table keeps the last N runs per subscription; cleanup of ancient
-- runs is a future housekeeping job once the retention policy for
-- generated reports is finalised.

CREATE TABLE IF NOT EXISTS qms_report_subscription (
    id BIGSERIAL PRIMARY KEY,

    name           VARCHAR(160) NOT NULL,
    user_id        BIGINT NOT NULL,                 -- owner / recipient
    enabled        BOOLEAN NOT NULL DEFAULT TRUE,

    report_kind    VARCHAR(30) NOT NULL
        CHECK (report_kind IN ('QMS_LOG','QMS_SUMMARY','MGMT_REVIEW')),
    record_type    VARCHAR(30),                     -- required for QMS_LOG / QMS_SUMMARY
    format         VARCHAR(10) NOT NULL DEFAULT 'PDF'
        CHECK (format IN ('PDF','XLSX','CSV')),

    cadence        VARCHAR(10) NOT NULL
        CHECK (cadence IN ('DAILY','WEEKLY','MONTHLY')),
    day_of_week    SMALLINT,                        -- 1=Mon … 7=Sun (WEEKLY)
    day_of_month   SMALLINT,                        -- 1-28         (MONTHLY)

    -- Window hint for LOG reports: how many trailing days to cover.
    -- NULL → scheduler picks a sensible default per cadence.
    window_days    SMALLINT,

    last_run_at    TIMESTAMP,
    next_due_at    TIMESTAMP NOT NULL,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_report_sub_user ON qms_report_subscription (user_id)   WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_report_sub_due  ON qms_report_subscription (next_due_at) WHERE is_deleted = FALSE AND enabled = TRUE;

CREATE TABLE IF NOT EXISTS qms_report_subscription_run (
    id BIGSERIAL PRIMARY KEY,
    subscription_id BIGINT NOT NULL REFERENCES qms_report_subscription(id) ON DELETE CASCADE,

    generated_at    TIMESTAMP NOT NULL,
    status          VARCHAR(20) NOT NULL
        CHECK (status IN ('GENERATED','EMAILED','FAILED')),
    error_message   TEXT,
    size_bytes      INTEGER,
    mime_type       VARCHAR(80),
    body            BYTEA,                           -- NULL when status=FAILED

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_report_sub_run_sub
    ON qms_report_subscription_run (subscription_id, generated_at DESC)
    WHERE is_deleted = FALSE;

-- Email template the subscription scheduler fires per successful run.
-- Kept forgiving of any single var being missing so a future reportKind
-- extra doesn't need another schema change.
INSERT INTO email_templates (code, display_name, subject, html_body, plain_body,
                             variables, enabled, created_at, updated_at, is_deleted)
VALUES
  ('REPORT_SUBSCRIPTION_READY',
   'Scheduled report ready',
   '[{{appName}}] {{subscriptionName}} ({{reportKind}}) is ready',
   '<p>Hi {{userName}},</p><p>Your scheduled report <strong>{{subscriptionName}}</strong> ({{reportKind}}) generated at {{generatedAt}} is ready.</p><p><a href="{{downloadUrl}}">Download {{filename}}</a></p><p>Stay subscribed from your <a href="{{baseUrl}}/settings/report-subscriptions">Report subscriptions</a> page.</p><p>— {{appName}}</p>',
   'Hi {{userName}},\n\nYour scheduled report {{subscriptionName}} ({{reportKind}}) generated at {{generatedAt}} is ready.\n\nDownload: {{downloadUrl}}\n({{filename}})\n\nManage: {{baseUrl}}/settings/report-subscriptions\n\n— {{appName}}',
   'appName,userName,subscriptionName,reportKind,generatedAt,downloadUrl,filename,baseUrl',
   TRUE, NOW(), NOW(), FALSE)
ON CONFLICT (code) DO NOTHING;
