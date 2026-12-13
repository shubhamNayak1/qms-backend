-- Phase 4 Stage 6B — three workflow-wide notification templates.
--
-- Builds on V82 (the email_templates seed is additive — V82 shipped
-- three auth-hardening templates; this one adds the QMS-workflow
-- templates every module reuses).
--
-- Deep-link URL is composed by the caller as {{baseUrl}}/<module-path>/
-- {{recordId}} — the façade merges baseUrl in automatically.

INSERT INTO email_templates (code, display_name, subject, html_body, plain_body,
                             variables, enabled, created_at, updated_at, is_deleted)
VALUES
  ('RECORD_STATUS_CHANGED',
   'Record status changed',
   '[{{appName}}] {{recordNumber}} · {{recordType}} moved to {{newStatus}}',
   '<p>Hi {{userName}},</p><p>A <strong>{{recordType}}</strong> record you''re assigned to has moved forward.</p><ul><li><strong>Record:</strong> {{recordNumber}} — {{recordTitle}}</li><li><strong>Category:</strong> {{category}}</li><li><strong>Status:</strong> {{previousStatus}} → <strong>{{newStatus}}</strong></li><li><strong>Actor:</strong> {{actor}}</li></ul><p><a href="{{deepLink}}">Open the record</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},\n\nA {{recordType}} record you are assigned to has moved forward:\n  Record:   {{recordNumber}} — {{recordTitle}}\n  Category: {{category}}\n  Status:   {{previousStatus}} → {{newStatus}}\n  Actor:    {{actor}}\n\nOpen: {{deepLink}}\n\n— {{appName}}',
   'appName,userName,recordType,recordNumber,recordTitle,category,previousStatus,newStatus,actor,deepLink',
   TRUE, NOW(), NOW(), FALSE),

  ('RECORD_DUE_SOON',
   'Record due soon',
   '[{{appName}}] {{recordNumber}} due in {{daysLeft}} day(s)',
   '<p>Hi {{userName}},</p><p>The <strong>{{recordType}}</strong> record assigned to you is due in <strong>{{daysLeft}} day(s)</strong>.</p><ul><li><strong>Record:</strong> {{recordNumber}} — {{recordTitle}}</li><li><strong>Category:</strong> {{category}}</li><li><strong>Status:</strong> {{status}}</li><li><strong>Due:</strong> {{dueDate}}</li></ul><p><a href="{{deepLink}}">Open the record</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},\n\nThe {{recordType}} record assigned to you is due in {{daysLeft}} day(s):\n  Record:   {{recordNumber}} — {{recordTitle}}\n  Category: {{category}}\n  Status:   {{status}}\n  Due:      {{dueDate}}\n\nOpen: {{deepLink}}\n\n— {{appName}}',
   'appName,userName,recordType,recordNumber,recordTitle,category,status,dueDate,daysLeft,deepLink',
   TRUE, NOW(), NOW(), FALSE),

  ('COMMENT_MENTION',
   'You were @-mentioned in a comment',
   '[{{appName}}] {{actor}} mentioned you on {{recordNumber}}',
   '<p>Hi {{userName}},</p><p><strong>{{actor}}</strong> mentioned you in a comment on <strong>{{recordType}} {{recordNumber}}</strong>:</p><blockquote style="margin:8px 0 8px 16px;padding-left:12px;border-left:3px solid #ccc;color:#555;">{{excerpt}}</blockquote><p><a href="{{deepLink}}">Open the discussion</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},\n\n{{actor}} mentioned you in a comment on {{recordType}} {{recordNumber}}:\n\n> {{excerpt}}\n\nOpen: {{deepLink}}\n\n— {{appName}}',
   'appName,userName,recordType,recordNumber,actor,excerpt,deepLink',
   TRUE, NOW(), NOW(), FALSE)

ON CONFLICT (code) DO NOTHING;
