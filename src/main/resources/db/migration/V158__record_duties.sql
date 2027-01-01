-- What a record still asks for outside its workflow: notices to customer and authority,
-- the end of a temporary change, the report of a complaint, and why no CAPA was needed.

ALTER TABLE qms_change_control
    ADD COLUMN IF NOT EXISTS customer_notification_note    TEXT,
    ADD COLUMN IF NOT EXISTS customer_notification_by      VARCHAR(150),
    ADD COLUMN IF NOT EXISTS regulatory_notification_note  TEXT,
    ADD COLUMN IF NOT EXISTS regulatory_notification_by    VARCHAR(150),
    ADD COLUMN IF NOT EXISTS temporary_ended_on            DATE,
    ADD COLUMN IF NOT EXISTS temporary_end_outcome         VARCHAR(20),
    ADD COLUMN IF NOT EXISTS temporary_end_note            TEXT,
    ADD COLUMN IF NOT EXISTS temporary_ended_by            VARCHAR(150);

ALTER TABLE qms_market_complaint
    ADD COLUMN IF NOT EXISTS authority_report_due DATE,
    ADD COLUMN IF NOT EXISTS authority_report_by  VARCHAR(150);

ALTER TABLE qms_deviation        ADD COLUMN IF NOT EXISTS capa_not_needed_reason TEXT, ADD COLUMN IF NOT EXISTS capa_not_needed_by VARCHAR(150);
ALTER TABLE qms_incident         ADD COLUMN IF NOT EXISTS capa_not_needed_reason TEXT, ADD COLUMN IF NOT EXISTS capa_not_needed_by VARCHAR(150);
ALTER TABLE qms_market_complaint ADD COLUMN IF NOT EXISTS capa_not_needed_reason TEXT, ADD COLUMN IF NOT EXISTS capa_not_needed_by VARCHAR(150);

INSERT INTO email_templates (code, display_name, subject, html_body, plain_body,
                             variables, enabled, created_at, updated_at, is_deleted)
VALUES
  ('RECORD_DUTY',
   'Something to do for a record',
   '[{{appName}}] {{recordNumber}}: {{duty}}',
   '<p>Hi {{userName}},</p><p>{{duty}}.</p><ul><li><strong>Record:</strong> {{recordNumber}} — {{recordTitle}}</li><li><strong>Due:</strong> {{dueDate}}</li></ul><p>When it is done, record it under "Still to do" in the record.</p><p><a href="{{deepLink}}">Open the record</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},' || E'\n\n' || '{{duty}}.' || E'\n' || '  Record: {{recordNumber}} — {{recordTitle}}' || E'\n' || '  Due:    {{dueDate}}' || E'\n\n' || 'When it is done, record it under "Still to do" in the record.' || E'\n' || 'Open: {{deepLink}}' || E'\n\n' || '— {{appName}}',
   'appName,userName,recordType,recordNumber,recordTitle,duty,dueDate,deepLink',
   TRUE, NOW(), NOW(), FALSE)
ON CONFLICT (code) DO NOTHING;
