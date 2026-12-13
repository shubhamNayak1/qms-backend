-- Phase 4 Stage 8E —
--   TM-8  Job Description content on the designation (role).
--   TM-9  already covered by lms_role_requirement (role → program).
--   TM-35 DOJ training-history import: enrich enrollments with a flag
--         + source tag so backdated records can be told apart from
--         live ones.
--
-- A designation already carries code/title/rank/description. The pharma
-- QMS SOP calls for a formal Job Description per role (what the person
-- does) and a Responsibilities section (what they are accountable for).
-- Keeping both as TEXT columns on qms_designation preserves one-row-
-- per-role and works with every screen that already looks it up.

ALTER TABLE qms_designation
    ADD COLUMN IF NOT EXISTS job_description  TEXT,
    ADD COLUMN IF NOT EXISTS responsibilities TEXT,
    ADD COLUMN IF NOT EXISTS jd_updated_at    TIMESTAMP;

COMMENT ON COLUMN qms_designation.job_description  IS 'Phase 4 Stage 8E TM-8 — JD body';
COMMENT ON COLUMN qms_designation.responsibilities IS 'Phase 4 Stage 8E TM-8 — accountability list';
COMMENT ON COLUMN qms_designation.jd_updated_at    IS 'Phase 4 Stage 8E TM-8 — last JD edit (auto)';

-- TM-35 — DOJ training-history flag.
-- A backdated enrollment is a legal record of training that happened
-- before the system was in use. It never had a live attempt, never
-- hit the scheduler, and must NOT be counted as fresh compliance for
-- due-date/overdue rules. is_backdated + imported_from let us filter
-- it out of those queries.

ALTER TABLE lms_enrollments
    ADD COLUMN IF NOT EXISTS is_backdated   BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS imported_from  VARCHAR(120);

COMMENT ON COLUMN lms_enrollments.is_backdated  IS 'Phase 4 Stage 8E TM-35 — pre-system history record';
COMMENT ON COLUMN lms_enrollments.imported_from IS 'Phase 4 Stage 8E TM-35 — import batch/source label';

CREATE INDEX IF NOT EXISTS idx_enrollment_backdated
    ON lms_enrollments (user_id, is_backdated);
