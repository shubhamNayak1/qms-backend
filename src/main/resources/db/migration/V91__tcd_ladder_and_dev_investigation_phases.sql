-- Phase 4 Stage 7G — TCD extension 2nd/3rd approval ladder
-- + Deviation Investigation 4-phase tracker (Problem / Contain / Analyse / Act).
--
-- Approval ladder: pharma convention escalates target-date extensions
-- by request count. First extension → HOD / QA Reviewer. Second →
-- QA Head. Third → Site Head. Fourth and beyond blocked outright —
-- the regulator reads a 4th extension as an unmanaged programme.
-- V91 adds two columns to the history row:
--   • approval_level          — 1, 2, or 3; derived server-side from
--                               the count of prior APPROVED rows + 1.
--   • required_approver_tier  — HOD / QA_HEAD / SITE_HEAD; the role
--                               whose decision at this level counts.
--
-- Investigation phases: every Deviation walks through 4 phases per the
-- reference deck: define the problem, contain the risk, analyse the
-- cause, act on the findings. Each phase is a narrative + completion
-- stamp pair. qms_deviation.inv_current_phase tracks the active phase
-- so the UI knows which card to open.

ALTER TABLE qms_tcd_extension_history
  ADD COLUMN IF NOT EXISTS approval_level          INTEGER,
  ADD COLUMN IF NOT EXISTS required_approver_tier  VARCHAR(30);

ALTER TABLE qms_deviation
  ADD COLUMN IF NOT EXISTS inv_current_phase              VARCHAR(20),
  ADD COLUMN IF NOT EXISTS inv_problem_narrative          TEXT,
  ADD COLUMN IF NOT EXISTS inv_problem_completed_at       TIMESTAMP,
  ADD COLUMN IF NOT EXISTS inv_problem_completed_by_name  VARCHAR(150),
  ADD COLUMN IF NOT EXISTS inv_contain_narrative          TEXT,
  ADD COLUMN IF NOT EXISTS inv_contain_completed_at       TIMESTAMP,
  ADD COLUMN IF NOT EXISTS inv_contain_completed_by_name  VARCHAR(150),
  ADD COLUMN IF NOT EXISTS inv_analyse_narrative          TEXT,
  ADD COLUMN IF NOT EXISTS inv_analyse_completed_at       TIMESTAMP,
  ADD COLUMN IF NOT EXISTS inv_analyse_completed_by_name  VARCHAR(150),
  ADD COLUMN IF NOT EXISTS inv_act_narrative              TEXT,
  ADD COLUMN IF NOT EXISTS inv_act_completed_at           TIMESTAMP,
  ADD COLUMN IF NOT EXISTS inv_act_completed_by_name      VARCHAR(150);
