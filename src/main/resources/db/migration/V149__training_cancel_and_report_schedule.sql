-- Who took a training away from a person, and why. The reason it was given for stays as it was.
ALTER TABLE lms_enrollments ADD COLUMN IF NOT EXISTS cancel_reason     VARCHAR(500);
ALTER TABLE lms_enrollments ADD COLUMN IF NOT EXISTS cancelled_by_name VARCHAR(150);
ALTER TABLE lms_enrollments ADD COLUMN IF NOT EXISTS cancelled_at      TIMESTAMP;

-- A saved report can run by itself: DAILY, WEEKLY or MONTHLY, at 07:00 site time. NULL = only by hand.
ALTER TABLE saved_reports ADD COLUMN IF NOT EXISTS schedule    VARCHAR(10);
ALTER TABLE saved_reports ADD COLUMN IF NOT EXISTS next_run_at TIMESTAMP;
CREATE INDEX IF NOT EXISTS idx_saved_reports_next_run ON saved_reports (next_run_at) WHERE next_run_at IS NOT NULL;
