-- The RA evaluation form of a Deviation asks for these two, but they were never
-- stored. NULL = not recorded (every deviation evaluated before this change).
ALTER TABLE qms_deviation
    ADD COLUMN IF NOT EXISTS regulatory_submission_required  BOOLEAN,
    ADD COLUMN IF NOT EXISTS regulatory_submission_reference TEXT;
