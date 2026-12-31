-- Every review of a trainee's evidence is kept: an induction has three (coordinator, HR, Head QA).
ALTER TABLE lms_compliance_reviews DROP CONSTRAINT IF EXISTS lms_compliance_reviews_submission_id_key;

-- The one refresh token of a sign-in session that may still be used.
ALTER TABLE user_sessions ADD COLUMN IF NOT EXISTS refresh_key VARCHAR(80);
