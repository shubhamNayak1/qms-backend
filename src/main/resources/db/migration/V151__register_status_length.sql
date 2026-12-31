-- PENDING_QUALIFICATION has 21 characters: new suppliers and equipment could not be saved.
ALTER TABLE qms_supplier  ALTER COLUMN status TYPE VARCHAR(30);
ALTER TABLE qms_equipment ALTER COLUMN status TYPE VARCHAR(30);
