-- P1 · Batch-11 — Investigation phase marker on Deviation.
--
-- TRackQS structures the investigation itself into three phases:
--
--   Phase I   — Preliminary / fact-finding (what happened, what batches).
--   Phase II  — Root cause analysis (6M, catalog pick, technique).
--   Phase III — Impact + CAPA scope (what else is affected, what we do).
--
-- Baseras’s Deviation flow has always been a single PENDING_VERIFICATION
-- stage with investigation_summary + investigation_technique_code + the
-- 6M multi-select on CAPA. We add an explicit phase marker so the same
-- Investigation panel can report the active phase, the regulator can
-- read "which phase is the deviation at", and PDFs can group fields
-- under the right phase heading.

ALTER TABLE qms_deviation
  ADD COLUMN IF NOT EXISTS investigation_phase VARCHAR(10);

COMMENT ON COLUMN qms_deviation.investigation_phase IS
  'P1 · Batch-11 — Investigation phase marker: PHASE_I (preliminary), '
  'PHASE_II (root-cause), PHASE_III (impact + CAPA). Captures the stage '
  'the investigator is at inside the single PENDING_VERIFICATION flow.';
