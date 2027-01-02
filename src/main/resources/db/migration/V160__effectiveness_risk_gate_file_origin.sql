-- Effectiveness check of a change control, two people for high risks, and files that came along from another record.

ALTER TABLE qms_change_control
    ADD COLUMN effectiveness_needed      BOOLEAN,
    ADD COLUMN effectiveness_plan_note   TEXT,
    ADD COLUMN effectiveness_plan_by     VARCHAR(150),
    ADD COLUMN effectiveness_due         DATE,
    ADD COLUMN effectiveness_result      VARCHAR(20) CHECK (effectiveness_result IN ('EFFECTIVE', 'NOT_EFFECTIVE')),
    ADD COLUMN effectiveness_note        TEXT,
    ADD COLUMN effectiveness_checked_on  DATE,
    ADD COLUMN effectiveness_checked_by  VARCHAR(150),
    ADD COLUMN effectiveness_capa_number VARCHAR(50);

-- Who scored the risk last, and the highest score it ever had: lowering it does not avoid the second person.
ALTER TABLE qms_risk
    ADD COLUMN scored_by_id BIGINT REFERENCES users(id),
    ADD COLUMN peak_rpn     INTEGER;
UPDATE qms_risk SET peak_rpn = rpn;
UPDATE qms_risk r SET scored_by_id = u.id FROM users u WHERE u.username = r.created_by;
ALTER TABLE qms_risk ALTER COLUMN peak_rpn SET NOT NULL;

ALTER TABLE qms_record_attachments
    ADD COLUMN copied_from_id BIGINT REFERENCES qms_record_attachments(id),
    ADD COLUMN origin_number  VARCHAR(50);
CREATE INDEX idx_attachment_origin ON qms_record_attachments(copied_from_id) WHERE copied_from_id IS NOT NULL;
