-- Stage 15A (Batch-6) — Root-cause catalogue.
--
-- TRackQS carries a canonical list of 32 root-cause categories grouped
-- under six families (Man / Machine / Material / Method / Measurement /
-- Environment — the 6M buckets used across pharma CAPA). Each CAPA
-- picks one OR MORE of these codes: a Deviation that stems from "SOP
-- not followed + inadequate training" is a real pattern, so single-pick
-- undercounts the true mix.
--
-- Data model:
--   qms_root_cause_category        — the 32-row master
--   Capa.root_cause_category_codes — CSV TEXT column of codes (NEW)
--
-- The existing VARCHAR(20) column (added in V90 as a placeholder) now
-- holds the FIRST picked code for back-compat with existing reports and
-- /reports/aggregation queries; the new TEXT column carries the full
-- picklist. Writers must keep both in sync — the service layer owns
-- that invariant.

-- ── Catalogue master ────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS qms_root_cause_category (
    code         VARCHAR(40) PRIMARY KEY,
    family       VARCHAR(20) NOT NULL,     -- MAN / MACHINE / MATERIAL / METHOD / MEASUREMENT / ENVIRONMENT
    sort_order   INTEGER     NOT NULL,
    label        VARCHAR(160) NOT NULL,
    description  TEXT,
    active       BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 32 standard categories. Ordering within each family matches the
-- TRackQS reference booklet; renumbering is OK but the codes are
-- stable (used in BI dashboards and historical reports).
INSERT INTO qms_root_cause_category (code, family, sort_order, label, description) VALUES
  -- MAN (human factors) ─────────────────────────────────────────────
  ('MAN_TRAIN_INSUFF',      'MAN',          1, 'Inadequate training',                    'Operator never trained on the specific SOP / procedure.'),
  ('MAN_TRAIN_LAPSED',      'MAN',          2, 'Training lapsed',                        'Operator trained but training expired or refresher missed.'),
  ('MAN_FOLLOW_SOP',        'MAN',          3, 'SOP not followed',                       'Procedure existed but operator did not follow it.'),
  ('MAN_FATIGUE_STRESS',    'MAN',          4, 'Fatigue / stress / workload',            'Shift pressure or fatigue degraded performance.'),
  ('MAN_INATTENTION',       'MAN',          5, 'Inattention / distraction',              'Lapse of attention — not a systemic skill gap.'),
  ('MAN_COMM_FAILURE',      'MAN',          6, 'Communication failure',                  'Handover / shift-change / cross-team information lost.'),
  ('MAN_UNAUTHORISED_ACT',  'MAN',          7, 'Unauthorised action',                    'Operator acted outside their authority / role.'),
  -- MACHINE (equipment) ────────────────────────────────────────────
  ('MACH_FAILURE',          'MACHINE',      1, 'Equipment failure / breakdown',          'Mechanical, electrical or control-system failure.'),
  ('MACH_CALIBRATION',      'MACHINE',      2, 'Calibration drift / out of range',       'Instrument calibration lapsed or drifted.'),
  ('MACH_MAINT_MISSED',     'MACHINE',      3, 'Preventive maintenance missed',          'PM overdue when the failure occurred.'),
  ('MACH_DESIGN',           'MACHINE',      4, 'Design / engineering inadequacy',        'Equipment design did not meet process need.'),
  ('MACH_SOFTWARE',         'MACHINE',      5, 'Software / firmware defect',             'Automation or control-system software bug.'),
  ('MACH_UTILITIES',        'MACHINE',      6, 'Utility failure (power, HVAC, water)',   'Supporting utility caused or contributed.'),
  -- MATERIAL (incoming / in-process) ───────────────────────────────
  ('MAT_SUPPLIER_QUALITY',  'MATERIAL',     1, 'Supplier quality issue',                 'Raw material / component defect from supplier.'),
  ('MAT_IN_SPEC_BUT_VAR',   'MATERIAL',     2, 'Material variability within spec',       'Within specification but variability caused issue.'),
  ('MAT_EXPIRED',           'MATERIAL',     3, 'Expired / overdue material',             'Used past retest / expiry date.'),
  ('MAT_WRONG_GRADE',       'MATERIAL',     4, 'Wrong grade / dispensing error',         'Incorrect material taken from inventory.'),
  ('MAT_CONTAMINATION',     'MATERIAL',     5, 'Contamination (microbial / chemical)',   'Foreign matter, cross-contamination.'),
  -- METHOD (procedure design) ──────────────────────────────────────
  ('METH_SOP_GAP',          'METHOD',       1, 'SOP gap / procedure ambiguity',          'SOP did not cover this scenario or was ambiguous.'),
  ('METH_OUTDATED',         'METHOD',       2, 'SOP outdated vs current practice',       'Procedure not updated after a change.'),
  ('METH_VALIDATION_GAP',   'METHOD',       3, 'Validation / qualification gap',         'Process / method / cleaning validation inadequate.'),
  ('METH_CHANGE_CONTROL',   'METHOD',       4, 'Change-control bypass',                  'Change introduced without going through CC.'),
  ('METH_SAMPLING_PLAN',    'METHOD',       5, 'Sampling plan / size inadequate',        'Sampling plan missed the problem.'),
  -- MEASUREMENT (QC / analytical) ──────────────────────────────────
  ('MEAS_METHOD_LIMIT',     'MEASUREMENT',  1, 'Analytical method limitation',           'Method could not detect / quantify the issue.'),
  ('MEAS_LAB_ERROR',        'MEASUREMENT',  2, 'Laboratory handling error',              'Sample prep / handling error in the lab.'),
  ('MEAS_INSTR_DRIFT',      'MEASUREMENT',  3, 'Instrument drift during run',            'Analytical instrument drift mid-analysis.'),
  ('MEAS_REFERENCE_STD',    'MEASUREMENT',  4, 'Reference standard issue',               'Reference standard expired / wrong / improperly stored.'),
  ('MEAS_SPEC_INADEQUATE',  'MEASUREMENT',  5, 'Specification inadequate',               'Specification did not catch the defect.'),
  -- ENVIRONMENT (facility / external) ──────────────────────────────
  ('ENV_HVAC_EXCURSION',    'ENVIRONMENT',  1, 'HVAC / cleanroom excursion',             'Temperature / humidity / pressure excursion.'),
  ('ENV_CROSS_CONTAM',      'ENVIRONMENT',  2, 'Cross-contamination risk from layout',   'Facility design enabled contamination path.'),
  ('ENV_PEST_FOREIGN',      'ENVIRONMENT',  3, 'Pest / foreign matter ingress',          'Facility integrity breach.'),
  ('ENV_EXTERNAL_EVENT',    'ENVIRONMENT',  4, 'External event (weather, utility outage)', 'External disruption reached the process.')
ON CONFLICT (code) DO NOTHING;

-- ── CAPA multi-select column ────────────────────────────────────────
-- Keeps V90's root_cause_category (single-code VARCHAR(20)) for the
-- back-compat report queries; adds a CSV TEXT column for the full
-- multi-pick. Service writers fill both.
ALTER TABLE qms_capa
  ADD COLUMN IF NOT EXISTS root_cause_category_codes TEXT;

CREATE INDEX IF NOT EXISTS idx_qms_root_cause_cat_family
  ON qms_root_cause_category (family, sort_order);
