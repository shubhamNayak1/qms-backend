-- Fixes from the acceptance test of 31 Dec 2026.

-- Columns the application writes but V90 / V92 left out: answering the
-- effectiveness questions and transferring records failed without them.
ALTER TABLE qms_capa_ec_answer
    ADD COLUMN IF NOT EXISTS created_by VARCHAR(100),
    ADD COLUMN IF NOT EXISTS updated_by VARCHAR(100),
    ADD COLUMN IF NOT EXISTS is_deleted BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE qms_record_transfer_line
    ADD COLUMN IF NOT EXISTS created_by VARCHAR(100),
    ADD COLUMN IF NOT EXISTS updated_by VARCHAR(100);

-- The Head of QA signs audit trail reviews, so they may open the audit trail.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.name IN ('MOD_AUDIT', 'AUDIT_VIEW', 'AUDIT_EXPORT')
WHERE r.name = 'QA_HEAD'
ON CONFLICT DO NOTHING;

-- A second standard role that approves documents: nobody may approve their own.
INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.name = 'DMS_APPROVE'
WHERE r.name = 'SITE_HEAD'
ON CONFLICT DO NOTHING;

-- Open records get the target date the dashboard already showed for them, so an
-- extension can be asked for. Change Control sets its own date at Head QA.
UPDATE qms_capa r SET target_completion_date = COALESCE(r.due_date, CAST(r.created_at + COALESCE(
        (SELECT p.max_days FROM tcd_policies p WHERE p.module_key = 'CAPA' AND p.is_deleted = FALSE), 30) * INTERVAL '1 day' AS date))
 WHERE r.target_completion_date IS NULL AND r.status LIKE 'PENDING%';
UPDATE qms_deviation r SET target_completion_date = COALESCE(r.due_date, CAST(r.created_at + COALESCE(
        (SELECT p.max_days FROM tcd_policies p WHERE p.module_key = 'DEVIATION' AND p.is_deleted = FALSE), 30) * INTERVAL '1 day' AS date))
 WHERE r.target_completion_date IS NULL AND r.status LIKE 'PENDING%';
UPDATE qms_incident r SET target_completion_date = COALESCE(r.due_date, CAST(r.created_at + COALESCE(
        (SELECT p.max_days FROM tcd_policies p WHERE p.module_key = 'INCIDENT' AND p.is_deleted = FALSE), 30) * INTERVAL '1 day' AS date))
 WHERE r.target_completion_date IS NULL AND r.status LIKE 'PENDING%';
UPDATE qms_market_complaint r SET target_completion_date = COALESCE(r.due_date, CAST(r.created_at + COALESCE(
        (SELECT p.max_days FROM tcd_policies p WHERE p.module_key = 'MARKET_COMPLAINT' AND p.is_deleted = FALSE), 45) * INTERVAL '1 day' AS date))
 WHERE r.target_completion_date IS NULL AND r.status LIKE 'PENDING%';

-- Neutral wording on printed reports: a customer's report carries the
-- customer's name, not ours. Only texts nobody has changed are replaced.
UPDATE qms_pdf_template SET cover_title = 'Quality report' WHERE cover_title = 'Baseras QMS report';
UPDATE qms_pdf_template SET header_line = '{title}'
 WHERE header_line LIKE 'Baseras QMS · %' OR header_line = 'Baseras Tech Pvt Ltd · 21 CFR Part 11 compliant';
UPDATE qms_pdf_template SET header_right = '{title}'
 WHERE header_right LIKE 'Baseras QMS · %' OR header_right = 'Baseras Tech Pvt Ltd · 21 CFR Part 11 compliant';
UPDATE qms_pdf_template SET footer_line = 'Electronically signed record. Do not distribute.' WHERE footer_line LIKE 'Generated via Baseras QMS.%';
UPDATE qms_pdf_template SET footer_left = 'Electronically signed record. Do not distribute.' WHERE footer_left LIKE 'Generated via Baseras QMS.%';

-- Who handed a training program in for review: that person may not approve it.
ALTER TABLE lms_programs ADD COLUMN IF NOT EXISTS submitted_by VARCHAR(150);

-- Findings of an audit, one by one, each with an owner and a due date.
CREATE TABLE IF NOT EXISTS qms_audit_finding (
    id              BIGSERIAL PRIMARY KEY,
    audit_id        BIGINT       NOT NULL REFERENCES qms_audit_schedule (id),
    finding_no      INTEGER      NOT NULL,
    severity        VARCHAR(20)  NOT NULL,
    text            TEXT         NOT NULL,
    owner_id        BIGINT       NOT NULL REFERENCES users (id),
    owner_name      VARCHAR(200) NOT NULL,
    due_date        DATE         NOT NULL,
    status          VARCHAR(20)  NOT NULL DEFAULT 'OPEN',
    outcome         TEXT,
    decided_by_name VARCHAR(150),
    decided_at      TIMESTAMP,
    capa_id         BIGINT,
    capa_number     VARCHAR(30),
    is_deleted      BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at      TIMESTAMP,
    created_by      VARCHAR(100),
    updated_by      VARCHAR(100),
    UNIQUE (audit_id, finding_no)
);
CREATE INDEX IF NOT EXISTS idx_audit_finding_owner ON qms_audit_finding (owner_id, status);

-- A record closed on the day it was raised was open for 0 days, not for a part of a day less than none.
DROP MATERIALIZED VIEW IF EXISTS bi_qms_dept_load;
DROP MATERIALIZED VIEW IF EXISTS bi_qms_monthly;
DROP MATERIALIZED VIEW IF EXISTS bi_qms_records;
CREATE MATERIALIZED VIEW bi_qms_records AS
    SELECT 'CAPA'::text              AS record_type, id, record_number, title, status,
           priority, assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id,
           created_at, closed_date,
           (COALESCE(closed_date, CURRENT_DATE) - created_at::date)::numeric AS days_open,
           site_id
      FROM qms_capa WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'DEVIATION', id, record_number, title, status, priority,
           assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id, created_at, closed_date,
           (COALESCE(closed_date, CURRENT_DATE) - created_at::date)::numeric,
           site_id
      FROM qms_deviation WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'INCIDENT', id, record_number, title, status, priority,
           assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id, created_at, closed_date,
           (COALESCE(closed_date, CURRENT_DATE) - created_at::date)::numeric,
           site_id
      FROM qms_incident WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'CHANGE_CONTROL', id, record_number, title, status, priority,
           assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id, created_at, closed_date,
           (COALESCE(closed_date, CURRENT_DATE) - created_at::date)::numeric,
           site_id
      FROM qms_change_control WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'MARKET_COMPLAINT', id, record_number, title, status, priority,
           assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id, created_at, closed_date,
           (COALESCE(closed_date, CURRENT_DATE) - created_at::date)::numeric,
           site_id
      FROM qms_market_complaint WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'OOS', id, record_number, title, status, priority,
           assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department_name AS department, department_id,
           created_at,
           closed_at::date AS closed_date,
           EXTRACT(EPOCH FROM (COALESCE(closed_at, NOW()) - created_at))/86400,
           NULL::bigint AS site_id
      FROM qms_oos WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'RISK', id, risk_number,
           title, status,
           CASE risk_level
               WHEN 'LOW'      THEN 'LOW'
               WHEN 'MEDIUM'   THEN 'MEDIUM'
               WHEN 'HIGH'     THEN 'HIGH'
               WHEN 'CRITICAL' THEN 'CRITICAL'
               ELSE 'MEDIUM'
           END AS priority,
           owner_id AS assigned_to_id, owner_name AS assigned_to_name,
           NULL::bigint AS raised_by_id,  owner_name AS raised_by_name,
           NULL::varchar AS department, department_id,
           created_at,
           CASE WHEN status = 'CLOSED' THEN updated_at::date ELSE NULL END AS closed_date,
           EXTRACT(EPOCH FROM (COALESCE(
               CASE WHEN status = 'CLOSED' THEN updated_at ELSE NULL END,
               NOW()) - created_at))/86400,
           NULL::bigint AS site_id
      FROM qms_risk WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'RECALL', id, recall_number,
           'Recall of ' || product_name AS title,
           status,
           CASE recall_class
               WHEN 'I'   THEN 'CRITICAL'
               WHEN 'II'  THEN 'HIGH'
               WHEN 'III' THEN 'MEDIUM'
               ELSE 'MEDIUM'
           END AS priority,
           initiated_by_id AS assigned_to_id, initiated_by_name AS assigned_to_name,
           initiated_by_id AS raised_by_id,   initiated_by_name AS raised_by_name,
           NULL::varchar AS department, NULL::bigint AS department_id,
           created_at,
           completed_at::date AS closed_date,
           EXTRACT(EPOCH FROM (COALESCE(completed_at, NOW()) - created_at))/86400,
           NULL::bigint AS site_id
      FROM qms_recall WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'APR', id, apr_number,
           'APR ' || product_name || ' ' || period_to::text AS title,
           status,
           'MEDIUM'::varchar AS priority,
           approved_by_id AS assigned_to_id, approved_by_name AS assigned_to_name,
           raised_by_id, raised_by_name,
           NULL::varchar AS department, NULL::bigint AS department_id,
           created_at,
           closed_at::date AS closed_date,
           EXTRACT(EPOCH FROM (COALESCE(closed_at, NOW()) - created_at))/86400,
           NULL::bigint AS site_id
      FROM qms_apr WHERE is_deleted = FALSE;

CREATE INDEX idx_bi_records_type   ON bi_qms_records (record_type);
CREATE INDEX idx_bi_records_status ON bi_qms_records (status);
CREATE INDEX idx_bi_records_dept   ON bi_qms_records (department_id);
CREATE INDEX idx_bi_records_site   ON bi_qms_records (site_id);
CREATE INDEX idx_bi_records_opened ON bi_qms_records (created_at);

CREATE MATERIALIZED VIEW bi_qms_monthly AS
    SELECT record_type,
           date_trunc('month', created_at)::date AS month,
           status,
           site_id,
           COUNT(*) AS n,
           AVG(days_open) AS avg_days_open
      FROM bi_qms_records
     GROUP BY record_type, month, status, site_id;

CREATE INDEX idx_bi_monthly_month ON bi_qms_monthly (month);
CREATE INDEX idx_bi_monthly_type  ON bi_qms_monthly (record_type);

CREATE MATERIALIZED VIEW bi_qms_dept_load AS
    SELECT COALESCE(department_id, 0) AS department_id,
           record_type,
           COUNT(*) FILTER (WHERE status NOT IN (
               'CLOSED','REJECTED','EFFECTIVENESS_VERIFIED',
               'COMPLETED','TERMINATED'
           )) AS open_count,
           PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY days_open) AS p95_days_open,
           AVG(days_open) AS avg_days_open
      FROM bi_qms_records
     GROUP BY department_id, record_type;
