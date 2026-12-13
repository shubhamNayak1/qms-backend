-- Phase 4 Stage 7F — CAPA Effectiveness Check 12-point questionnaire
-- + root-cause-driven re-categorisation.
--
-- Effectiveness Check questionnaire: TRackQS / regulator reference docs
-- list 12 standard questions a QA Reviewer answers before accepting an
-- effectiveness-assessment cycle. The master (qms_capa_ec_question)
-- holds the canonical text; qms_capa_ec_answer carries one row per
-- (assessment, question) pair with Yes/No + narrative remark.
--
-- Re-categorisation: once the root cause is identified the Assignee /
-- QA Reviewer may need to re-classify the CAPA category (Critical →
-- Major, Major → Minor, and so on). Three columns preserve the
-- audit trail: original_category (stamped once when the first change
-- happens), recategorized_at (timestamp), recategorization_reason
-- (narrative — mandatory on the change).

-- ── Questionnaire master ────────────────────────────────────────────
CREATE TABLE IF NOT EXISTS qms_capa_ec_question (
    code         VARCHAR(40) PRIMARY KEY,
    sort_order   INTEGER     NOT NULL,
    question     TEXT        NOT NULL,
    active       BOOLEAN     NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

INSERT INTO qms_capa_ec_question (code, sort_order, question) VALUES
  ('EC01',  1,  'Have all planned CAPA actions been implemented as documented?'),
  ('EC02',  2,  'Has the root cause been eliminated, not just the symptom?'),
  ('EC03',  3,  'Is there objective evidence (data, records) of effectiveness?'),
  ('EC04',  4,  'Has the recurrence rate for the same deviation/incident dropped since implementation?'),
  ('EC05',  5,  'Have related SOPs / procedures / specifications been updated?'),
  ('EC06',  6,  'Has training on the updated procedures been completed and recorded?'),
  ('EC07',  7,  'Have other products / lines / sites been assessed for the same issue (horizontal coverage)?'),
  ('EC08',  8,  'Is routine monitoring (trend review, metrics) in place to detect reoccurrence?'),
  ('EC09',  9,  'Have the preventive actions reduced the risk to an acceptable level?'),
  ('EC10', 10,  'Are there any unintended consequences from the CAPA that require follow-up?'),
  ('EC11', 11,  'Has the change been formally communicated to all affected departments / stakeholders?'),
  ('EC12', 12,  'Is the CAPA considered fully effective based on the above evidence?')
ON CONFLICT (code) DO NOTHING;

-- ── Per-assessment answers ──────────────────────────────────────────
CREATE TABLE IF NOT EXISTS qms_capa_ec_answer (
    id              BIGSERIAL PRIMARY KEY,
    assessment_id   BIGINT       NOT NULL,
    question_code   VARCHAR(40)  NOT NULL,
    answer          VARCHAR(10),       -- YES / NO / N_A
    remark          TEXT,
    answered_by_id  BIGINT,
    answered_by_name VARCHAR(150),
    answered_at     TIMESTAMP,
    created_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_capa_ec_answer_assess_q UNIQUE (assessment_id, question_code)
);

CREATE INDEX IF NOT EXISTS idx_qca_ec_answer_assess
  ON qms_capa_ec_answer (assessment_id);

-- ── CAPA re-categorisation audit fields ─────────────────────────────
ALTER TABLE qms_capa
  ADD COLUMN IF NOT EXISTS root_cause_narrative    TEXT,
  ADD COLUMN IF NOT EXISTS root_cause_category     VARCHAR(20),
  ADD COLUMN IF NOT EXISTS original_category       VARCHAR(20),
  ADD COLUMN IF NOT EXISTS recategorized_at        TIMESTAMP,
  ADD COLUMN IF NOT EXISTS recategorization_reason TEXT;
