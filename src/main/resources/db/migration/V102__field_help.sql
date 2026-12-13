-- Phase 4 Stage 9F — Admin-editable field help text.
--
-- One row per (module, field_key). Modules are informal namespaces
-- the UI picks when rendering a tooltip, not an enum: new modules
-- can be added without a schema change. The label column stores the
-- user-facing field name as a non-authoritative convenience so the
-- admin list is readable without a lookup elsewhere.

CREATE TABLE IF NOT EXISTS qms_field_help (
    id BIGSERIAL PRIMARY KEY,

    module       VARCHAR(40)  NOT NULL,
    field_key    VARCHAR(120) NOT NULL,
    label        VARCHAR(200),
    help_text    TEXT         NOT NULL,
    sort_order   INTEGER      NOT NULL DEFAULT 0,

    enabled      BOOLEAN      NOT NULL DEFAULT TRUE,

    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    created_by   BIGINT,
    updated_by   BIGINT,
    is_deleted   BOOLEAN      NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_field_help UNIQUE (module, field_key)
);

CREATE INDEX IF NOT EXISTS idx_field_help_module
    ON qms_field_help (module)
    WHERE is_deleted = FALSE AND enabled = TRUE;

-- Baseline seed — the fields the QMS modules currently surface on
-- their Create dialogs and detail views. Admin can edit any row's
-- help_text (or disable it) from the new admin tab.
INSERT INTO qms_field_help (module, field_key, label, help_text, sort_order) VALUES
    -- Common across QMS
    ('COMMON', 'title',           'Title',         'One-line summary. Keep it specific enough that a reviewer can tell two similar records apart at a glance.', 10),
    ('COMMON', 'description',     'Description',   'What happened or what you are proposing. Include context (equipment, batch, product, site) and impact.', 20),
    ('COMMON', 'priority',        'Priority',      'CRITICAL: patient / regulatory risk. HIGH: supply or quality impact likely. MEDIUM: contained. LOW: housekeeping.', 30),
    ('COMMON', 'category',        'Category',      'Classification used by the Summary report and the Stage-6 trend dashboard. Pick the closest match; new values stay editable by admin.', 40),
    ('COMMON', 'department',      'Department',    'The department that OWNS the investigation — not necessarily where the event was first noticed.', 50),
    ('COMMON', 'assignee',        'Assignee',      'The one person accountable for progressing this record through the next workflow step. Leave blank to let the department lead assign.', 60),
    ('COMMON', 'root_cause',      'Root cause',    'Document the root cause once the investigation finishes, not before. Earlier in the flow this field should stay blank.', 70),
    ('COMMON', 'target_completion_date', 'Target completion', 'Planned closure date. The Overdue Escalation job (Stage 8K) raises notifications 3 days before this slips.', 80),
    -- CAPA specifics
    ('CAPA',   'parent_record',   'Parent record', 'If this CAPA was triggered by a Deviation / Complaint / Audit finding, link the parent so the audit chain is complete.', 10),
    ('CAPA',   'capa_type',       'CAPA type',     'CORRECTIVE: action on something that already failed. PREVENTIVE: action on a risk that could cause failure.', 20),
    ('CAPA',   'effectiveness_check_date', 'Effectiveness check date', 'Future date for checking the CAPA actually worked. Required before closure; a verifier other than the implementer signs on that date.', 30),
    -- Deviation specifics
    ('DEVIATION', 'batch_number', 'Batch number',  'Primary batch affected. Related batches go in the batch-impact section inside the record.', 10),
    ('DEVIATION', 'deviation_type', 'Deviation type', 'PLANNED (change was approved in advance) or UNPLANNED. Planned deviations still need a Change Control downstream.', 20),
    -- Incident specifics
    ('INCIDENT', 'safety_impact', 'Safety impact', 'Any personnel or environmental impact gets described here. Flag CRITICAL priority if any injury occurred.', 10),
    -- Change Control specifics
    ('CHANGE_CONTROL', 'change_type', 'Change type', 'MAJOR: regulatory submission needed. MINOR: internal review sufficient. Use the risk tool in Stage 4 to decide.', 10),
    ('CHANGE_CONTROL', 'risk_assessment', 'Risk assessment', 'Attach the completed risk matrix as a PDF; the inline text is the executive summary of that matrix.', 20),
    -- Market Complaint specifics
    ('MARKET_COMPLAINT', 'complainant', 'Complainant', 'Who reported the complaint. Internal name only — the customer-facing name goes in the customer_representative field on the record.', 10),
    ('MARKET_COMPLAINT', 'complaint_received_date', 'Complaint received date', 'Date the complaint reached the company. The 30-day complaint-response clock starts here, not on the record-created date.', 20)
ON CONFLICT (module, field_key) DO NOTHING;
