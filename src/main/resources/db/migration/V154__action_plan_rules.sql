-- Action plans: mandatory or not, what was really done, and every extension kept.
ALTER TABLE qms_department_action_items ADD COLUMN mandatory BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE qms_department_action_items ADD COLUMN action_taken TEXT;

CREATE TABLE qms_action_item_extension (
    id             BIGSERIAL PRIMARY KEY,
    action_item_id BIGINT       NOT NULL REFERENCES qms_department_action_items(id),
    previous_date  DATE,
    new_date       DATE         NOT NULL,
    reason         TEXT         NOT NULL,
    extended_by    VARCHAR(150) NOT NULL,
    extended_at    TIMESTAMP    NOT NULL
);
CREATE INDEX idx_action_item_extension_item ON qms_action_item_extension(action_item_id);

-- The extensions known so far, one per action plan.
INSERT INTO qms_action_item_extension (action_item_id, previous_date, new_date, reason, extended_by, extended_at)
SELECT id, target_date, extension_date, COALESCE(NULLIF(TRIM(extension_reason), ''), 'No reason was asked for at the time'), 'Not recorded', COALESCE(updated_at, created_at)
  FROM qms_department_action_items WHERE extension_date IS NOT NULL;
