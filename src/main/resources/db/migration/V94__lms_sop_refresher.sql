-- Phase 4 Stage 8C (TM-33) — SOP refresher auto-scheduler.
--
-- Adds a per-program refresher window. When set, a daily scheduler
-- re-enrolls every user whose most recent COMPLETED enrollment for
-- this program is older than N months. 6 and 12 are the typical pharma
-- cadences (half-yearly / yearly) but the column is flexible: any
-- positive integer is accepted. NULL = no refresher (existing default
-- for programs that never need one, e.g. one-shot inductions).
--
-- Idempotency note: the scheduler checks for an open follow-on
-- enrollment (status NOT IN terminal set) for the same user+program
-- before creating one, so running the job more than once in the same
-- day is safe.

ALTER TABLE lms_training_programs
    ADD COLUMN IF NOT EXISTS refresher_interval_months INTEGER;

COMMENT ON COLUMN lms_training_programs.refresher_interval_months IS
    'Phase 4 Stage 8C TM-33 — months between SOP refresher enrollments; NULL = no refresher';
