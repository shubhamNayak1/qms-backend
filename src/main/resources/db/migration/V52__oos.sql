-- Phase 3 Block #1 — Out-of-Specification (OOS) lab investigation.
--
-- 21 CFR 211.192 + FDA "Out-of-Specification Test Results" guidance.
-- Phases map to the TRACKQS manual section 5.19:
--   IA   Preliminary analyst / supervisor review (invalidate-or-escalate)
--   IB   Lab investigation (retest aliquot, calibration, equipment)
--   II   Full investigation — production + QA
--   III  Retesting / resampling if II is inconclusive
--
-- Outcome determines closure path:
--   INVALIDATED    — assignable cause found (e.g. broken vial, user error)
--   CONFIRMED_OOS  — true OOS, batch rejected or reworked; auto-link to CAPA
--   INCONCLUSIVE   — no assignable cause, result stands, batch disposition per QA

CREATE TABLE IF NOT EXISTS qms_oos (
    id BIGSERIAL PRIMARY KEY,

    -- QmsRecord common columns
    record_number    VARCHAR(30)  NOT NULL UNIQUE,
    record_type      VARCHAR(30)  NOT NULL DEFAULT 'OOS',
    title            VARCHAR(255) NOT NULL,
    description      TEXT,
    status           VARCHAR(30)  NOT NULL DEFAULT 'DRAFT',
    priority         VARCHAR(20)  NOT NULL DEFAULT 'MEDIUM',

    assigned_to_id       BIGINT,
    assigned_to_name     VARCHAR(150),
    raised_by_id         BIGINT,
    raised_by_name       VARCHAR(150),
    department_id        BIGINT,
    department_name      VARCHAR(150),

    raised_date          DATE,
    due_date             DATE,
    closed_at            TIMESTAMP,

    -- OOS-specific columns
    product_name         VARCHAR(200) NOT NULL,
    batch_number         VARCHAR(80)  NOT NULL,
    test_name            VARCHAR(200) NOT NULL,
    test_method          VARCHAR(200),
    specification        VARCHAR(200),         -- e.g. "≤ 0.5% (w/w)"
    observed_result      VARCHAR(200),
    sample_reference     VARCHAR(120),
    analyst_id           BIGINT,
    analyst_name         VARCHAR(150),
    lims_reference       VARCHAR(120),

    oos_phase            VARCHAR(30) NOT NULL DEFAULT 'IA_PRELIMINARY'
        CHECK (oos_phase IN ('IA_PRELIMINARY','IB_LAB_INVESTIGATION',
                             'II_FULL_INVESTIGATION','III_RETESTING')),

    phase_ia_narrative   TEXT,
    phase_ib_narrative   TEXT,
    phase_ii_narrative   TEXT,
    phase_iii_narrative  TEXT,

    oos_outcome          VARCHAR(30)
        CHECK (oos_outcome IS NULL
               OR oos_outcome IN ('INVALIDATED','CONFIRMED_OOS','INCONCLUSIVE')),
    outcome_justification TEXT,
    linked_capa_id       BIGINT,                -- set when outcome = CONFIRMED_OOS

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_oos_status      ON qms_oos (status)         WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_oos_product     ON qms_oos (product_name)   WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_oos_batch       ON qms_oos (batch_number)   WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_oos_phase       ON qms_oos (oos_phase)      WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_oos_raised_by   ON qms_oos (raised_by_id)   WHERE is_deleted = FALSE;
