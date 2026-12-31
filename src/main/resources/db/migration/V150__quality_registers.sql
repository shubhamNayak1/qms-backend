-- Quality registers on screen: OOS, OOT, risks, suppliers, recalls, product reviews, equipment.
INSERT INTO permissions (name, display_name, module, description, is_deleted, created_at, created_by) VALUES
    ('REGISTER_VIEW',    'View Quality Registers',     'QMS_REGISTERS', 'See OOS, OOT, risks, suppliers, recalls, product reviews and equipment.', FALSE, NOW(), 'SYSTEM'),
    ('OOS_MANAGE',       'OOS: Raise and Investigate', 'QMS_REGISTERS', 'Raise an out-of-specification result and write the investigation phases.', FALSE, NOW(), 'SYSTEM'),
    ('OOS_DECIDE',       'OOS: Close or Send Back',    'QMS_REGISTERS', 'QA decision on a finished OOS investigation. Not for the person who raised it.', FALSE, NOW(), 'SYSTEM'),
    ('OOT_RULES',        'OOT: Set Limits',            'QMS_REGISTERS', 'Add and change the trend limits of a test.', FALSE, NOW(), 'SYSTEM'),
    ('OOT_RESULTS',      'OOT: Enter Results, Answer Signals', 'QMS_REGISTERS', 'Enter test results and answer out-of-trend signals.', FALSE, NOW(), 'SYSTEM'),
    ('RISK_MANAGE',      'Risk: Assess and Control',   'QMS_REGISTERS', 'Add risks, score them (FMEA) and keep their controls.', FALSE, NOW(), 'SYSTEM'),
    ('RISK_REVIEW',      'Risk: Review, Accept, Close','QMS_REGISTERS', 'Record the periodic review of a risk, accept or close it.', FALSE, NOW(), 'SYSTEM'),
    ('SUPPLIER_MANAGE',  'Supplier: Add and Change',   'QMS_REGISTERS', 'Keep the supplier list and suspend suppliers.', FALSE, NOW(), 'SYSTEM'),
    ('SUPPLIER_QUALIFY', 'Supplier: Qualify',          'QMS_REGISTERS', 'Record supplier audits and qualifications.', FALSE, NOW(), 'SYSTEM'),
    ('RECALL_MANAGE',    'Recall: Manage',             'QMS_REGISTERS', 'Start and run a product recall with its batches and notices.', FALSE, NOW(), 'SYSTEM'),
    ('APR_MANAGE',       'Product Review: Prepare',    'QMS_REGISTERS', 'Prepare the annual product review.', FALSE, NOW(), 'SYSTEM'),
    ('APR_DECIDE',       'Product Review: Approve',    'QMS_REGISTERS', 'Approve, reject and close an annual product review. Not for the person who prepared it.', FALSE, NOW(), 'SYSTEM'),
    ('EQUIPMENT_MANAGE', 'Equipment: Manage',          'QMS_REGISTERS', 'Keep the equipment list, calibrations, maintenance and qualifications.', FALSE, NOW(), 'SYSTEM')
ON CONFLICT (name) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.module = 'QMS_REGISTERS'
 WHERE r.name = 'QA_HEAD'
    OR (r.name = 'QA'        AND p.name NOT IN ('OOS_DECIDE', 'APR_DECIDE', 'RISK_REVIEW'))
    OR (r.name = 'SITE_HEAD' AND p.name IN ('REGISTER_VIEW', 'APR_DECIDE', 'RISK_REVIEW'))
    OR (r.name = 'HOD'       AND p.name IN ('REGISTER_VIEW', 'OOS_MANAGE', 'OOT_RESULTS', 'RISK_MANAGE', 'EQUIPMENT_MANAGE'))
    OR (r.name IN ('ADMIN', 'SUPER_ADMIN', 'REVIEWER', 'RA', 'INITIATOR') AND p.name = 'REGISTER_VIEW')
ON CONFLICT DO NOTHING;

-- Every entered test result is kept, so runs and drifts are found without a LIMS sending the history.
CREATE TABLE qms_oot_result (
    id              BIGSERIAL PRIMARY KEY,
    rule_id         BIGINT        NOT NULL REFERENCES qms_oot_rule(id),
    batch_number    VARCHAR(80),
    observed_value  NUMERIC(16,6) NOT NULL,
    observed_at     TIMESTAMP     NOT NULL,
    entered_by_name VARCHAR(150),
    signal_id       BIGINT REFERENCES qms_oot_signal(id)
);
CREATE INDEX idx_oot_result_rule ON qms_oot_result(rule_id, observed_at);
ALTER TABLE qms_oot_signal ADD COLUMN IF NOT EXISTS acknowledged_by_name VARCHAR(150);

ALTER TABLE qms_risk_review DROP CONSTRAINT IF EXISTS qms_risk_review_outcome_check;
ALTER TABLE qms_risk_review ADD CONSTRAINT qms_risk_review_outcome_check
    CHECK (outcome IN ('UNCHANGED','RESCORED','MITIGATION_UPDATED','ACCEPTED','REOPENED','CLOSED'));

ALTER TABLE qms_recall ADD COLUMN IF NOT EXISTS closing_note TEXT;

-- Files of a register entry (audit reports, calibration certificates, raw data).
CREATE TABLE qms_register_file (
    id               BIGSERIAL PRIMARY KEY,
    register_key     VARCHAR(20)  NOT NULL,
    record_id        BIGINT       NOT NULL,
    file_name        VARCHAR(255) NOT NULL,
    content_type     VARCHAR(150),
    size_bytes       BIGINT       NOT NULL,
    data             BYTEA        NOT NULL,
    uploaded_by_name VARCHAR(150),
    uploaded_at      TIMESTAMP    NOT NULL
);
CREATE INDEX idx_register_file ON qms_register_file(register_key, record_id);
