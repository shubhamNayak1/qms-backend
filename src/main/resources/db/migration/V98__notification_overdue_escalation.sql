-- Phase 4 Stage 8H — reporting-manager escalation template for
-- overdue QMS records (CAPA / Deviation / CC / Incident / Market
-- Complaint). The sweep fires once a day; both the assignee and
-- their reporting manager receive the same template so the
-- reporting line sees what the direct owner is failing to close.
--
-- Column names and table name follow the schema established in
-- V47__email_templates.sql and seeded by V82__notification_plumbing.sql:
-- the table is `email_templates`, the body columns are
-- html_body / plain_body, and the on/off flag is `enabled`.

INSERT INTO email_templates (code, display_name, subject, html_body, plain_body,
                             variables, enabled, created_at, updated_at, is_deleted)
VALUES
  ('RECORD_OVERDUE_ESCALATION',
   'Record overdue — escalation',
   '[{{appName}}] {{recordNumber}} overdue by {{daysOverdue}} day(s)',
   '<p>Hi {{userName}},</p><p>A <strong>{{recordType}}</strong> record is <strong>overdue by {{daysOverdue}} day(s)</strong>.</p><ul><li><strong>Record:</strong> {{recordNumber}} — {{recordTitle}}</li><li><strong>Assignee:</strong> {{assigneeName}}</li><li><strong>Category:</strong> {{category}}</li><li><strong>Status:</strong> {{status}}</li><li><strong>Due:</strong> {{dueDate}}</li></ul><p>You are receiving this because you are {{recipientRole}}.</p><p><a href="{{deepLink}}">Open the record</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},\n\nA {{recordType}} record is overdue by {{daysOverdue}} day(s):\n  Record:   {{recordNumber}} — {{recordTitle}}\n  Assignee: {{assigneeName}}\n  Category: {{category}}\n  Status:   {{status}}\n  Due:      {{dueDate}}\n\nYou are receiving this because you are {{recipientRole}}.\n\nOpen: {{deepLink}}\n\n— {{appName}}',
   'appName,userName,recordType,recordNumber,recordTitle,assigneeName,category,status,dueDate,daysOverdue,recipientRole,deepLink',
   TRUE, NOW(), NOW(), FALSE)
ON CONFLICT (code) DO NOTHING;
