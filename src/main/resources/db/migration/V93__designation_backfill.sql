-- Phase 4 Stage 7K — backfill users.designation_id from users.designation.
--
-- The users table carries both the legacy free-text {@code designation}
-- column (VARCHAR(100)) and the FK {@code designation_id} introduced in
-- V74. The two should stay in lock-step but historic rows that pre-date
-- V74 only have the string. This one-shot backfill matches the string to
-- qms_designation.title (case-insensitive, trim-sensitive) and fills
-- the FK where it is currently null. Idempotent: WHERE designation_id
-- IS NULL means re-running after admin edits is a no-op.
--
-- Rows where the string does not match any Designation are left
-- unchanged; the admin re-run endpoint (DesignationBackfillService)
-- produces the "unmatched" report so the operator can either create
-- the missing designation master row or correct the string.

UPDATE users u
   SET designation_id = d.id
  FROM qms_designation d
 WHERE u.designation_id IS NULL
   AND u.designation IS NOT NULL
   AND LOWER(TRIM(u.designation)) = LOWER(TRIM(d.title))
   AND d.is_deleted = FALSE;
