-- Phase 4 Stage 7A — Change Control taxonomy
-- Quality System × Subtype — the TRackQS pharma-regulator convention
-- every CC gets filed under. 6 top-level quality systems, 17 subtypes.
-- Seeded via ON CONFLICT DO NOTHING so a reseed is safe.

CREATE TABLE IF NOT EXISTS qms_cc_quality_system (
    code         VARCHAR(40)  PRIMARY KEY,
    display_name VARCHAR(120) NOT NULL,
    sort_order   INT          NOT NULL DEFAULT 0,
    is_active    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS qms_cc_subtype (
    code                 VARCHAR(60)  PRIMARY KEY,
    display_name         VARCHAR(160) NOT NULL,
    quality_system_code  VARCHAR(40)  NOT NULL
        REFERENCES qms_cc_quality_system(code) ON DELETE RESTRICT,
    sort_order           INT          NOT NULL DEFAULT 0,
    is_active            BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS ix_cc_subtype_qs
    ON qms_cc_subtype (quality_system_code);

-- Two new columns on the Change Control fact table.
ALTER TABLE qms_change_control
    ADD COLUMN IF NOT EXISTS quality_system_code VARCHAR(40),
    ADD COLUMN IF NOT EXISTS cc_subtype_code     VARCHAR(60);

-- No FK on the row — a reclassification of an old CC should not
-- fail if a taxonomy code is deactivated. The read side resolves
-- display_name via join when needed.

INSERT INTO qms_cc_quality_system (code, display_name, sort_order) VALUES
    ('PRODUCT',       'Product',        10),
    ('PROCESS',       'Process',        20),
    ('FACILITY',      'Facility',       30),
    ('EQUIPMENT',     'Equipment',      40),
    ('DOCUMENTATION', 'Documentation',  50),
    ('SYSTEMS',       'Systems',        60)
ON CONFLICT (code) DO NOTHING;

INSERT INTO qms_cc_subtype (code, display_name, quality_system_code, sort_order) VALUES
    ('PRODUCT_FORMULATION',       'Formulation / composition',          'PRODUCT',       10),
    ('PRODUCT_PACKAGING',         'Packaging / labelling',              'PRODUCT',       20),
    ('PRODUCT_SPECIFICATION',     'Product specification',              'PRODUCT',       30),
    ('PROCESS_MANUFACTURING',     'Manufacturing process',              'PROCESS',       10),
    ('PROCESS_ANALYTICAL',        'Analytical method',                  'PROCESS',       20),
    ('PROCESS_CLEANING',          'Cleaning procedure',                 'PROCESS',       30),
    ('FACILITY_LAYOUT',           'Facility layout / utility',          'FACILITY',      10),
    ('FACILITY_HVAC',             'HVAC / environmental',               'FACILITY',      20),
    ('EQUIPMENT_QUALIFICATION',   'New equipment qualification',        'EQUIPMENT',     10),
    ('EQUIPMENT_MODIFICATION',    'Equipment modification / spare',     'EQUIPMENT',     20),
    ('EQUIPMENT_SOFTWARE',        'Equipment software / firmware',      'EQUIPMENT',     30),
    ('DOC_SOP',                   'SOP / BMR / BPR',                    'DOCUMENTATION', 10),
    ('DOC_SPECIFICATION',         'Raw material / API specification',   'DOCUMENTATION', 20),
    ('DOC_VALIDATION',            'Validation protocol / report',       'DOCUMENTATION', 30),
    ('SYSTEMS_COMPUTER',          'Computerised system',                'SYSTEMS',       10),
    ('SYSTEMS_IT_INFRA',          'IT infrastructure',                  'SYSTEMS',       20),
    ('SYSTEMS_SUPPLIER',          'Supplier / vendor change',           'SYSTEMS',       30)
ON CONFLICT (code) DO NOTHING;
