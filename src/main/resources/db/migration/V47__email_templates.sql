-- Phase 2 Block #17 — externalised email templates.
--
-- A template is a named block of HTML that the (future) EmailSender renders
-- with {{var}} placeholders. Keeping them in the DB rather than in classpath
-- resources lets a doc controller edit copy without a redeploy, and the
-- tenant row carries the branding (logo URL, header colour, from-address)
-- so each customer sees their own identity.

CREATE TABLE IF NOT EXISTS email_templates (
    id            BIGSERIAL PRIMARY KEY,
    code          VARCHAR(80)  NOT NULL UNIQUE,   -- WORKFLOW_SUBMIT, CAPA_DUE_SOON, WEEKLY_DIGEST, …
    display_name  VARCHAR(160) NOT NULL,
    subject       VARCHAR(255) NOT NULL,
    html_body     TEXT         NOT NULL,
    plain_body    TEXT         NULL,
    variables     TEXT         NULL,              -- comma-separated placeholder names for the editor
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_email_tpl_code ON email_templates (code) WHERE is_deleted = FALSE;

-- Per-tenant branding — single-row keyed on 'DEFAULT' until the multi-site
-- tenant work (Phase 3) lands. UPSERT target.
CREATE TABLE IF NOT EXISTS email_branding (
    tenant_key     VARCHAR(40)  PRIMARY KEY,
    logo_url       VARCHAR(500),
    header_color   VARCHAR(30),
    from_name      VARCHAR(160),
    from_address   VARCHAR(160),
    footer_html    TEXT,
    updated_at     TIMESTAMP NOT NULL DEFAULT NOW()
);

INSERT INTO email_branding (tenant_key, from_name, header_color)
VALUES ('DEFAULT', 'Baseras QMS', '#1976d2')
ON CONFLICT (tenant_key) DO NOTHING;

-- Seed the templates the common workflow events will use. Edit via admin UI.
INSERT INTO email_templates (code, display_name, subject, html_body, variables)
VALUES
  ('WORKFLOW_SUBMIT',  'Workflow — submitted',  'New {{recordType}} submitted: {{recordNumber}}',
    '<p>Hello {{recipientName}},</p><p><strong>{{initiator}}</strong> has submitted {{recordNumber}} — {{title}} — for your review.</p><p>{{comment}}</p><p><a href="{{recordUrl}}">Open record</a></p>',
    'recipientName,initiator,recordType,recordNumber,title,comment,recordUrl'),
  ('WORKFLOW_APPROVED','Workflow — approved',   '{{recordType}} {{recordNumber}} approved',
    '<p>Hello {{recipientName}},</p><p>{{approver}} approved {{recordNumber}} — {{title}}.</p><p>{{comment}}</p><p><a href="{{recordUrl}}">Open record</a></p>',
    'recipientName,approver,recordType,recordNumber,title,comment,recordUrl'),
  ('WORKFLOW_REJECTED','Workflow — rejected',   '{{recordType}} {{recordNumber}} rejected',
    '<p>Hello {{recipientName}},</p><p>{{rejecter}} returned {{recordNumber}} — {{title}} — for rework.</p><p>{{comment}}</p><p><a href="{{recordUrl}}">Open record</a></p>',
    'recipientName,rejecter,recordType,recordNumber,title,comment,recordUrl'),
  ('WEEKLY_DIGEST',    'Weekly summary digest', 'Your QMS weekly summary',
    '<p>Hello {{recipientName}},</p><p>You have <strong>{{dueCount}}</strong> records due this week, and <strong>{{overdueCount}}</strong> overdue.</p><p><a href="{{dashboardUrl}}">Open dashboard</a></p>',
    'recipientName,dueCount,overdueCount,dashboardUrl')
ON CONFLICT (code) DO NOTHING;
