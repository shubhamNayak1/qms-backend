-- Phase 4 Stage 7E — Change Control CFT selection + Customer/Regulatory
-- notification toggles.
--
-- CFT (Cross-Functional Team) selection: before the dept-comment fan-out
-- the QA Reviewer picks who should comment. Two modes:
--   • GROUP      — a predefined CFT roster (e.g. Technical CFT, Full Site CFT).
--                  qms_cft_group.member_department_ids holds the CSV of
--                  department ids that make up the roster.
--   • INDIVIDUAL — the Reviewer picks one or more depts manually; the ids
--                  land in qms_change_control.cft_individual_dept_ids as CSV.
--
-- Downstream, the existing dept-comment / dept-attachment fan-out walks
-- whichever list the mode resolves to — no change needed to the engine
-- fan-out code (that already keys off QmsDepartmentComment rows, which
-- the UI writes per selected dept). This stage just stores the selection
-- so a reviewer re-opening the record sees what was picked.
--
-- Customer / Regulatory notification: distinct from the existing
-- regulatory_submission_* columns (which model the RA dossier submission
-- before approval). These new columns model the post-approval obligation
-- to NOTIFY downstream customers / authorities that the change is live,
-- plus a send-timestamp so audit reports show when outreach happened.

-- ── CFT groups master ────────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS qms_cft_group (
    code                    VARCHAR(40)  PRIMARY KEY,
    name                    VARCHAR(100) NOT NULL,
    description             TEXT,
    member_department_ids   VARCHAR(1000),
    active                  BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order              INTEGER      DEFAULT 100,
    created_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Three canonical CFT groups the industry reference docs list. The
-- member_department_ids CSV is intentionally empty so the admin UI fills
-- it in per site — hard-coding department ids would break the seed on
-- every new instance.
INSERT INTO qms_cft_group (code, name, description, sort_order)
VALUES
  ('TECHNICAL_CFT', 'Technical CFT',
   'Core technical review team: R&D, QA, QC, Engineering, Production.', 10),
  ('REGULATORY_CFT', 'Regulatory CFT',
   'Compliance-heavy review team: QA, RA, DRA, Pharmacovigilance.', 20),
  ('FULL_SITE_CFT', 'Full Site CFT',
   'Every department on site — used for site-wide process / facility changes.', 30)
ON CONFLICT (code) DO NOTHING;

-- ── CC columns for CFT selection + notifications ─────────────────────
ALTER TABLE qms_change_control
  ADD COLUMN IF NOT EXISTS cft_mode                        VARCHAR(20),
  ADD COLUMN IF NOT EXISTS cft_group_code                  VARCHAR(40),
  ADD COLUMN IF NOT EXISTS cft_individual_dept_ids         VARCHAR(1000),
  ADD COLUMN IF NOT EXISTS customer_notification_required  BOOLEAN DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS customer_notification_email     VARCHAR(255),
  ADD COLUMN IF NOT EXISTS customer_notification_sent      BOOLEAN DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS customer_notification_sent_at   TIMESTAMP,
  ADD COLUMN IF NOT EXISTS regulatory_notification_required  BOOLEAN DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS regulatory_notification_authority VARCHAR(255),
  ADD COLUMN IF NOT EXISTS regulatory_notification_sent      BOOLEAN DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS regulatory_notification_sent_at   TIMESTAMP;
