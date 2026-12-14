-- P1 · Batch-9 — LMS: per-program qualification criteria (TM-13).
--
-- A training program needs a free-text "how you pass" field — e.g. "≥80%
-- on written test + supervisor sign-off + 2 weeks on-the-floor shadow",
-- or "attend the full session + sign the attendance sheet". TRackQS
-- exposes this per program; we add it as a TEXT column so each
-- program's coordinator can author the criteria at create time.

ALTER TABLE lms_training_program
  ADD COLUMN IF NOT EXISTS qualification_criteria TEXT;

COMMENT ON COLUMN lms_training_program.qualification_criteria IS
  'P1 · Batch-9 — free-text qualification / pass criteria (TM-13). '
  'Printed on the enrollment completion certificate and on the program '
  'detail card so trainee + coordinator see the bar before signing off.';
