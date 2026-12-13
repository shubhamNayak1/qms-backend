-- Phase 2 Block #1: Effectiveness-Check scheduler
--
-- The seed-at-closure flow already lays down one qms_capa_assessments row per
-- scheduled EC cycle with a due_date. What was missing: a daily scheduler
-- that notices when a PENDING row crosses its due_date, so the responsible
-- dept gets nudged and the CAPA shows up on the overdue dashboard tile.
--
-- Adding overdue_flagged_at gives us idempotency: the scheduler flags each
-- row exactly once no matter how often it runs. Clearing the flag is the
-- caller's responsibility when the row moves off PENDING.

ALTER TABLE qms_capa_assessments
    ADD COLUMN IF NOT EXISTS overdue_flagged_at TIMESTAMP;

-- Partial index — only PENDING rows past their due_date are interesting.
CREATE INDEX IF NOT EXISTS idx_qca_pending_due
    ON qms_capa_assessments (due_date)
 WHERE status = 'PENDING' AND is_deleted = FALSE;

COMMENT ON COLUMN qms_capa_assessments.overdue_flagged_at IS
    'Set the first time EffectivenessCheckScheduler notices this PENDING row has crossed its due date. NULL means not-yet-flagged; stays set after the row leaves PENDING (historical trail).';
