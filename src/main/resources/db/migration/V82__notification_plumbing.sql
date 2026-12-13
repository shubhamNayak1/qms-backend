-- Phase 4 Stage 6A — Notification plumbing.
--
-- Three tables + three pre-seeded templates so the notification façade
-- has a ready-to-use surface the day it ships:
--
--   qms_email_delivery_log  — append-only audit of every outbound email,
--                             what template it rendered from, which
--                             user it went to, and the transport result
--   qms_user_notify_pref    — per-user opt-in / opt-out at the event-
--                             code level. Default = enabled (missing
--                             row means allow). A row with enabled =
--                             FALSE opts the user out of that event.
--   email_templates (seed)  — 3 templates the auth-hardening wave will
--                             consume as soon as this ships:
--                             PASSWORD_EXPIRING / PASSWORD_EXPIRED /
--                             NEW_DEVICE_SIGN_IN

CREATE TABLE IF NOT EXISTS qms_email_delivery_log (
    id                BIGSERIAL PRIMARY KEY,
    template_code     VARCHAR(80)  NOT NULL,
    recipient         VARCHAR(255) NOT NULL,
    recipient_user_id BIGINT,
    subject           VARCHAR(255),
    outcome           VARCHAR(20)  NOT NULL
        CHECK (outcome IN ('SENT','FAILED','SKIPPED_DISABLED','SKIPPED_NO_RECIPIENT')),
    error_message     TEXT,
    transport         VARCHAR(20)  NOT NULL
        CHECK (transport IN ('SMTP','CONSOLE','NOOP')),
    dispatched_at     TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_email_log_recipient
    ON qms_email_delivery_log (recipient_user_id, dispatched_at DESC);
CREATE INDEX IF NOT EXISTS idx_email_log_template
    ON qms_email_delivery_log (template_code, dispatched_at DESC);


CREATE TABLE IF NOT EXISTS qms_user_notify_pref (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT      NOT NULL REFERENCES users(id),
    event_code      VARCHAR(80) NOT NULL,
    enabled         BOOLEAN     NOT NULL DEFAULT TRUE,

    created_at      TIMESTAMP,
    updated_at      TIMESTAMP,
    created_by      VARCHAR(100),
    updated_by      VARCHAR(100),
    is_deleted      BOOLEAN     NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_notify_pref_user_event UNIQUE (user_id, event_code)
);

CREATE INDEX IF NOT EXISTS idx_notify_pref_user
    ON qms_user_notify_pref (user_id) WHERE is_deleted = FALSE;


-- Seed the three templates. The code column is the Phase 2 #17 natural
-- key; a conflict means the row is already there — admin edits take
-- precedence, so DO NOTHING (never overwrite).
INSERT INTO email_templates (code, display_name, subject, html_body, plain_body,
                             variables, enabled, created_at, updated_at, is_deleted)
VALUES
  ('PASSWORD_EXPIRING',
   'Password expiring soon',
   'Your {{appName}} password expires in {{daysLeft}} day(s)',
   '<p>Hi {{userName}},</p><p>Your <strong>{{appName}}</strong> password will expire in <strong>{{daysLeft}} day(s)</strong>. Please change it before <strong>{{expiryDate}}</strong> to avoid being locked out of the system.</p><p><a href="{{changePasswordUrl}}">Change password now</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},\n\nYour {{appName}} password will expire in {{daysLeft}} day(s). Please change it before {{expiryDate}} to avoid being locked out.\n\nChange password: {{changePasswordUrl}}\n\n— {{appName}}',
   'appName,userName,daysLeft,expiryDate,changePasswordUrl',
   TRUE, NOW(), NOW(), FALSE),

  ('PASSWORD_EXPIRED',
   'Password expired',
   'Your {{appName}} password has expired',
   '<p>Hi {{userName}},</p><p>Your <strong>{{appName}}</strong> password has expired and must be changed at next sign-in. You will be prompted automatically.</p><p><a href="{{changePasswordUrl}}">Sign in and change your password</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},\n\nYour {{appName}} password has expired and must be changed at next sign-in.\n\nSign in: {{changePasswordUrl}}\n\n— {{appName}}',
   'appName,userName,changePasswordUrl',
   TRUE, NOW(), NOW(), FALSE),

  ('NEW_DEVICE_SIGN_IN',
   'New device signed in to your account',
   'New sign-in to your {{appName}} account',
   '<p>Hi {{userName}},</p><p>We noticed a sign-in to your <strong>{{appName}}</strong> account from a device we haven''t seen before.</p><ul><li><strong>When:</strong> {{signedAtIso}}</li><li><strong>Browser:</strong> {{userAgent}}</li><li><strong>Network:</strong> {{subnet}}</li></ul><p>If this was you, no action is needed. If not, change your password immediately and contact your QA administrator.</p><p><a href="{{manageDevicesUrl}}">Manage your known devices</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},\n\nA new sign-in to your {{appName}} account:\nWhen: {{signedAtIso}}\nBrowser: {{userAgent}}\nNetwork: {{subnet}}\n\nIf this was not you, change your password immediately.\n\nManage devices: {{manageDevicesUrl}}\n\n— {{appName}}',
   'appName,userName,signedAtIso,userAgent,subnet,manageDevicesUrl',
   TRUE, NOW(), NOW(), FALSE)

ON CONFLICT (code) DO NOTHING;
