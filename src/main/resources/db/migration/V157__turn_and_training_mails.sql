-- Mails to the person whose step it is, and mails about training.

INSERT INTO email_templates (code, display_name, subject, html_body, plain_body,
                             variables, enabled, created_at, updated_at, is_deleted)
VALUES
  ('RECORD_ACTION_NEEDED',
   'Record waits for you',
   '[{{appName}}] {{recordNumber}} waits for you: {{status}}',
   '<p>Hi {{userName}},</p><p>A {{recordType}} record waits for you.</p><ul><li><strong>Record:</strong> {{recordNumber}} — {{recordTitle}}</li><li><strong>Status:</strong> {{status}}</li><li><strong>Due:</strong> {{dueDate}}</li><li><strong>Passed on by:</strong> {{actor}}</li></ul><p><a href="{{deepLink}}">Open the record</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},' || E'\n\n' || 'A {{recordType}} record waits for you:' || E'\n' || '  Record:       {{recordNumber}} — {{recordTitle}}' || E'\n' || '  Status:       {{status}}' || E'\n' || '  Due:          {{dueDate}}' || E'\n' || '  Passed on by: {{actor}}' || E'\n\n' || 'Open: {{deepLink}}' || E'\n\n' || '— {{appName}}',
   'appName,userName,recordType,recordNumber,recordTitle,status,dueDate,actor,deepLink',
   TRUE, NOW(), NOW(), FALSE),
  ('TRAINING_ASSIGNED',
   'Training assigned',
   '[{{appName}}] Training for you: {{courseTitle}}',
   '<p>Hi {{userName}},</p><p>{{message}}</p><ul><li><strong>Course:</strong> {{courseCode}} — {{courseTitle}}</li><li><strong>Due:</strong> {{dueDate}}</li></ul><p><a href="{{deepLink}}">Open my training</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},' || E'\n\n' || '{{message}}' || E'\n' || '  Course: {{courseCode}} — {{courseTitle}}' || E'\n' || '  Due:    {{dueDate}}' || E'\n\n' || 'Open: {{deepLink}}' || E'\n\n' || '— {{appName}}',
   'appName,userName,courseCode,courseTitle,dueDate,message,deepLink',
   TRUE, NOW(), NOW(), FALSE),
  ('TRAINING_DUE_SOON',
   'Training or certificate due soon',
   '[{{appName}}] {{headline}}: {{courseTitle}}',
   '<p>Hi {{userName}},</p><p>{{message}}</p><ul><li><strong>Course:</strong> {{courseCode}} — {{courseTitle}}</li><li><strong>Due:</strong> {{dueDate}}</li></ul><p><a href="{{deepLink}}">Open my training</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},' || E'\n\n' || '{{message}}' || E'\n' || '  Course: {{courseCode}} — {{courseTitle}}' || E'\n' || '  Due:    {{dueDate}}' || E'\n\n' || 'Open: {{deepLink}}' || E'\n\n' || '— {{appName}}',
   'appName,userName,headline,courseCode,courseTitle,dueDate,message,deepLink',
   TRUE, NOW(), NOW(), FALSE),
  ('TRAINING_OVERDUE',
   'Training overdue',
   '[{{appName}}] {{headline}}',
   '<p>Hi {{userName}},</p><p>{{message}}</p><p style="white-space:pre-line">{{details}}</p><p><a href="{{deepLink}}">Open the training</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},' || E'\n\n' || '{{message}}' || E'\n\n' || '{{details}}' || E'\n\n' || 'Open: {{deepLink}}' || E'\n\n' || '— {{appName}}',
   'appName,userName,headline,message,details,deepLink',
   TRUE, NOW(), NOW(), FALSE)
ON CONFLICT (code) DO NOTHING;

-- These mails now also go to people who are not the assigned person.
UPDATE email_templates SET
    html_body  = REPLACE(html_body,  'record you''re assigned to has moved forward', 'record you raised or are assigned to has moved'),
    plain_body = REPLACE(plain_body, 'record you are assigned to has moved forward', 'record you raised or are assigned to has moved')
WHERE code = 'RECORD_STATUS_CHANGED';
UPDATE email_templates SET
    html_body  = REPLACE(html_body,  'record assigned to you is due', 'record that waits for you is due'),
    plain_body = REPLACE(plain_body, 'record assigned to you is due', 'record that waits for you is due')
WHERE code = 'RECORD_DUE_SOON';
UPDATE email_templates SET
    html_body  = REPLACE(html_body,  'Assignee:', 'Waits for:'),
    plain_body = REPLACE(plain_body, 'Assignee:', 'Waits for:')
WHERE code = 'RECORD_OVERDUE_ESCALATION';

-- Older templates were stored with a written backslash-n instead of a new line.
UPDATE email_templates SET plain_body = REPLACE(plain_body, '\n', E'\n') WHERE plain_body LIKE '%\\n%';
