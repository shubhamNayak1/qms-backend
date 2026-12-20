-- Nothing may be deleted (21 CFR Part 11 / company rule): retention can no
-- longer purge. Any policy set to PURGE becomes ARCHIVE, which keeps the
-- record and flags it archived. Past PURGE rows in the action log stay as
-- history.
UPDATE qms_retention_policy SET action = 'ARCHIVE', updated_at = NOW() WHERE action = 'PURGE';

ALTER TABLE qms_retention_policy DROP CONSTRAINT IF EXISTS qms_retention_policy_action_check;
ALTER TABLE qms_retention_policy
    ADD CONSTRAINT qms_retention_policy_action_check CHECK (action IN ('NOOP', 'ARCHIVE'));
