-- Nothing is deleted: removing someone from a user group now ends the
-- membership (removed_at / removed_by) instead of deleting the row, so the
-- group's membership history is kept. Adding them again reactivates the row.
ALTER TABLE qms_user_group_members
    ADD COLUMN IF NOT EXISTS removed_at TIMESTAMP,
    ADD COLUMN IF NOT EXISTS removed_by VARCHAR(150);
