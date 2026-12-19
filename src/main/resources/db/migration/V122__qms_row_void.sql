-- Rows inside a QMS record are never deleted: they are voided with a reason.
-- A voided row keeps is_deleted = TRUE (so every workflow gate, PDF and
-- auto-spawn rule keeps skipping it, as before) and records who voided it,
-- when and why. The record screen still shows it, struck through.
ALTER TABLE qms_line_items
    ADD COLUMN IF NOT EXISTS void_reason VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS voided_by   VARCHAR(150),
    ADD COLUMN IF NOT EXISTS voided_at   TIMESTAMP;
ALTER TABLE qms_department_comments
    ADD COLUMN IF NOT EXISTS void_reason VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS voided_by   VARCHAR(150),
    ADD COLUMN IF NOT EXISTS voided_at   TIMESTAMP;
ALTER TABLE qms_department_action_items
    ADD COLUMN IF NOT EXISTS void_reason VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS voided_by   VARCHAR(150),
    ADD COLUMN IF NOT EXISTS voided_at   TIMESTAMP;
ALTER TABLE qms_department_attachments
    ADD COLUMN IF NOT EXISTS void_reason VARCHAR(1000),
    ADD COLUMN IF NOT EXISTS voided_by   VARCHAR(150),
    ADD COLUMN IF NOT EXISTS voided_at   TIMESTAMP;
