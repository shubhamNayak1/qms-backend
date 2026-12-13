-- Phase 3 Block #7 — equipment master + qualification + calibration.

CREATE TABLE IF NOT EXISTS qms_equipment (
    id BIGSERIAL PRIMARY KEY,

    equipment_tag  VARCHAR(80)  NOT NULL UNIQUE,
    name           VARCHAR(200) NOT NULL,
    model          VARCHAR(120),
    serial_no      VARCHAR(120),
    manufacturer   VARCHAR(160),
    location       VARCHAR(200),
    department_id  BIGINT,
    criticality    VARCHAR(10) NOT NULL DEFAULT 'MEDIUM'
        CHECK (criticality IN ('LOW','MEDIUM','HIGH','CRITICAL')),

    status         VARCHAR(20) NOT NULL DEFAULT 'IN_SERVICE'
        CHECK (status IN ('IN_SERVICE','PENDING_QUALIFICATION','UNDER_MAINTENANCE','RETIRED')),

    installed_on       DATE,
    next_calibration_on DATE,
    next_pm_on         DATE,
    calibration_interval_months SMALLINT DEFAULT 12,
    pm_interval_months SMALLINT DEFAULT 6,

    notes          TEXT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_equip_status ON qms_equipment (status) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_equip_next_cal ON qms_equipment (next_calibration_on) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_equip_next_pm ON qms_equipment (next_pm_on) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_equipment_event (
    id BIGSERIAL PRIMARY KEY,
    equipment_id BIGINT NOT NULL REFERENCES qms_equipment(id),

    kind VARCHAR(20) NOT NULL
        CHECK (kind IN ('IQ','OQ','PQ','CALIBRATION','PM','REPAIR','DECOMMISSION')),

    performed_at TIMESTAMP NOT NULL,
    performed_by_id BIGINT,
    performed_by_name VARCHAR(150),

    outcome VARCHAR(20) NOT NULL
        CHECK (outcome IN ('PASS','FAIL','DEVIATION')),
    narrative TEXT,
    report_ref VARCHAR(500),
    next_due_on DATE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_equip_event_eq
    ON qms_equipment_event (equipment_id, performed_at DESC)
    WHERE is_deleted = FALSE;
