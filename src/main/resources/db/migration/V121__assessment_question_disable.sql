-- Nothing is deleted: assessment questions are disabled instead.
-- A disabled question stays with the assessment (and in past attempts'
-- history) but is not shown to trainees and does not count toward marks.
ALTER TABLE lms_assessment_questions
    ADD COLUMN IF NOT EXISTS is_disabled BOOLEAN NOT NULL DEFAULT FALSE;
