-- Phase 4 Stage 7C — CAPA Corrective / Preventive split + Interim Controls
-- + TCD-over-30-day justification.
--
-- Pharma convention (TRackQS reference): a CAPA is almost always a mix of
-- a Corrective action (what fixes the symptom now) and a Preventive action
-- (what stops a recurrence). The legacy model lumped both into a single
-- preventive_action TEXT column and used capa_type (Corrective / Preventive /
-- Both) as a string flag. Reviewers can't tell which text belongs where, and
-- the "Both" case loses the distinction entirely.
--
-- V87 adds:
--   • corrective_action       — companion to preventive_action, so Both now
--                               carries two separate narratives.
--   • interim_controls        — the immediate containment the Initiator put
--                               in place before the CAPA is executed.
--   • tcd_justification       — mandatory free-text when the Initiator /
--                               Assignee sets a target completion date more
--                               than 30 calendar days out from today
--                               (enforced in the service layer).
--
-- Columns are TEXT / nullable so historic rows pass unchanged. The service
-- gate only applies when a new TCD is set / changed via applyCapaFields.

ALTER TABLE qms_capa
  ADD COLUMN IF NOT EXISTS corrective_action   TEXT,
  ADD COLUMN IF NOT EXISTS interim_controls    TEXT,
  ADD COLUMN IF NOT EXISTS tcd_justification   TEXT;
