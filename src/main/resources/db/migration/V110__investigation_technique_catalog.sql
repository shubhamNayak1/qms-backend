-- Stage 15A (Batch-7) — Investigation technique catalogue + per-Deviation
-- investigation number.
--
-- TRackQS surfaces an "Investigation" tab inside Deviation (Incidents
-- and OOS reuse the same fields). The investigator picks a technique
-- from a canonical list and the system stamps an INV-number so the
-- investigation can be cited in CAPA reports and ERP exports without
-- quoting the whole Deviation number.
--
-- Data model:
--   qms_investigation_technique — the canonical picklist
--   qms_deviation.investigation_technique_code — FK-style code
--   qms_deviation.investigation_number         — "INV-" + zero-padded id
--
-- investigation_number is nullable. It is stamped the first time the
-- investigation_summary column becomes non-null (service layer owns
-- that invariant); once stamped it never changes, so a Deviation that
-- is reopened keeps the original INV-number.

-- ── Technique catalogue ─────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS qms_investigation_technique (
    code         VARCHAR(40) PRIMARY KEY,
    sort_order   INTEGER     NOT NULL,
    label        VARCHAR(160) NOT NULL,
    description  TEXT,
    active       BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO qms_investigation_technique (code, sort_order, label, description) VALUES
  ('FIVE_WHY',    1, '5 Why Analysis',                      'Iterative interrogation — ask "why" until the systemic cause surfaces.'),
  ('FISHBONE',    2, 'Fishbone / Ishikawa Diagram',         'Cause-and-effect diagram grouped by the 6M families.'),
  ('FAULT_TREE',  3, 'Fault Tree Analysis (FTA)',           'Top-down Boolean logic tree from the undesired event.'),
  ('FMEA',        4, 'Failure Mode & Effects Analysis',     'Systematic review of failure modes with RPN scoring.'),
  ('PARETO',      5, 'Pareto Analysis',                     'Frequency-sorted chart to focus on the vital few causes.'),
  ('KEPNER_TREGOE', 6, 'Kepner-Tregoe Problem Analysis',    'Structured problem specification (is / is-not analysis).'),
  ('BARRIER',     7, 'Barrier / Change Analysis',           'Which barriers failed, and what changed vs the baseline.'),
  ('RCT',         8, 'Root-Cause Tree',                     'Decision-tree style walk through contributing factors.'),
  ('A3',          9, 'A3 Problem-Solving',                  'Toyota-style single-page problem statement + countermeasures.'),
  ('PDCA',       10, 'PDCA / Deming Cycle',                 'Plan–Do–Check–Act iterative improvement.')
ON CONFLICT (code) DO NOTHING;

-- ── Deviation fields ────────────────────────────────────────────────
ALTER TABLE qms_deviation
  ADD COLUMN IF NOT EXISTS investigation_technique_code VARCHAR(40),
  ADD COLUMN IF NOT EXISTS investigation_number         VARCHAR(40);

CREATE UNIQUE INDEX IF NOT EXISTS uq_qms_deviation_inv_number
  ON qms_deviation (investigation_number)
  WHERE investigation_number IS NOT NULL;
