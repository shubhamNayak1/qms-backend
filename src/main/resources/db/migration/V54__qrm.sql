-- Phase 3 Block #3 — Quality Risk Management per ICH Q9.
--
-- Three tables:
--   qms_risk              The risk-register row. Carries context
--                         (process area, product, source), the current
--                         severity × occurrence × detectability scores
--                         and the derived RPN. Soft-link columns to the
--                         QMS record that raised the risk (CC, Deviation,
--                         complaint) so impact assessments feed the
--                         register.
--   qms_risk_control      Existing + proposed mitigations against a
--                         risk, with before/after scoring. Multiple
--                         rows per risk.
--   qms_risk_review       Periodic review audit — one row per cycle.

CREATE TABLE IF NOT EXISTS qms_risk (
    id BIGSERIAL PRIMARY KEY,

    risk_number       VARCHAR(30) NOT NULL UNIQUE,
    title             VARCHAR(255) NOT NULL,
    description       TEXT,

    process_area      VARCHAR(160),
    product_name      VARCHAR(200),
    risk_source       VARCHAR(30) NOT NULL DEFAULT 'INTERNAL'
        CHECK (risk_source IN ('INTERNAL','REGULATORY','SUPPLIER','CUSTOMER','ENVIRONMENTAL')),

    severity          SMALLINT NOT NULL CHECK (severity      BETWEEN 1 AND 5),
    occurrence        SMALLINT NOT NULL CHECK (occurrence    BETWEEN 1 AND 5),
    detectability     SMALLINT NOT NULL CHECK (detectability BETWEEN 1 AND 5),
    rpn               SMALLINT NOT NULL,                       -- severity × occurrence × detectability
    risk_level        VARCHAR(10) NOT NULL DEFAULT 'LOW'
        CHECK (risk_level IN ('LOW','MEDIUM','HIGH','CRITICAL')),

    status            VARCHAR(20) NOT NULL DEFAULT 'OPEN'
        CHECK (status IN ('OPEN','MITIGATING','ACCEPTED','CLOSED')),

    owner_id          BIGINT,
    owner_name        VARCHAR(150),
    department_id     BIGINT,

    source_record_type VARCHAR(30),               -- CHANGE_CONTROL / DEVIATION / MARKET_COMPLAINT
    source_record_id   BIGINT,

    review_frequency_months SMALLINT DEFAULT 12,
    next_review_date  DATE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_risk_level  ON qms_risk (risk_level) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_risk_status ON qms_risk (status)     WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_risk_source
    ON qms_risk (source_record_type, source_record_id)
    WHERE source_record_id IS NOT NULL AND is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_risk_control (
    id BIGSERIAL PRIMARY KEY,
    risk_id      BIGINT NOT NULL REFERENCES qms_risk(id),

    kind         VARCHAR(20) NOT NULL DEFAULT 'EXISTING'
        CHECK (kind IN ('EXISTING','PROPOSED','IMPLEMENTED')),
    description  TEXT NOT NULL,
    owner_name   VARCHAR(150),
    due_date     DATE,
    completed_at TIMESTAMP,

    post_severity      SMALLINT CHECK (post_severity      IS NULL OR post_severity      BETWEEN 1 AND 5),
    post_occurrence    SMALLINT CHECK (post_occurrence    IS NULL OR post_occurrence    BETWEEN 1 AND 5),
    post_detectability SMALLINT CHECK (post_detectability IS NULL OR post_detectability BETWEEN 1 AND 5),
    post_rpn           SMALLINT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_risk_control_risk ON qms_risk_control (risk_id) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_risk_review (
    id BIGSERIAL PRIMARY KEY,
    risk_id       BIGINT NOT NULL REFERENCES qms_risk(id),

    reviewed_at   TIMESTAMP NOT NULL,
    reviewed_by_id BIGINT,
    reviewed_by_name VARCHAR(150),
    outcome       VARCHAR(20) NOT NULL
        CHECK (outcome IN ('UNCHANGED','RESCORED','MITIGATION_UPDATED','CLOSED')),
    narrative     TEXT,
    next_review_date DATE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_risk_review_risk ON qms_risk_review (risk_id, reviewed_at DESC) WHERE is_deleted = FALSE;
