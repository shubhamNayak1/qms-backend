-- Phase 3 Block #6 — supplier qualification.

CREATE TABLE IF NOT EXISTS qms_supplier (
    id BIGSERIAL PRIMARY KEY,

    supplier_code     VARCHAR(40) NOT NULL UNIQUE,
    legal_name        VARCHAR(255) NOT NULL,
    contact_email     VARCHAR(160),
    contact_phone     VARCHAR(40),
    country           VARCHAR(80),
    category          VARCHAR(40) NOT NULL DEFAULT 'RAW_MATERIAL'
        CHECK (category IN ('RAW_MATERIAL','PACKAGING','SERVICES','EQUIPMENT','CONTRACT_MFG')),

    status            VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT','PENDING_QUALIFICATION','APPROVED','SUSPENDED','DISQUALIFIED')),

    criticality       VARCHAR(10) NOT NULL DEFAULT 'MEDIUM'
        CHECK (criticality IN ('LOW','MEDIUM','HIGH','CRITICAL')),

    next_requal_date  DATE,
    requal_interval_months SMALLINT DEFAULT 24,

    notes             TEXT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_supplier_status ON qms_supplier (status) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_supplier_requal ON qms_supplier (next_requal_date) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_supplier_qualification (
    id BIGSERIAL PRIMARY KEY,
    supplier_id       BIGINT NOT NULL REFERENCES qms_supplier(id),

    kind              VARCHAR(20) NOT NULL DEFAULT 'INITIAL'
        CHECK (kind IN ('INITIAL','REQUALIFICATION','FOR_CAUSE')),
    assessed_at       TIMESTAMP NOT NULL,
    assessor_id       BIGINT,
    assessor_name     VARCHAR(150),

    outcome           VARCHAR(20) NOT NULL
        CHECK (outcome IN ('APPROVED','CONDITIONAL','REJECTED')),
    audit_score       SMALLINT,
    narrative         TEXT,
    report_ref        VARCHAR(500),

    valid_until       DATE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_supplier_qual_supplier
    ON qms_supplier_qualification (supplier_id, assessed_at DESC)
    WHERE is_deleted = FALSE;
