-- Phase 4 Stage 10A — extend bi_qms_records to cover OOS / Recall / APR / Risk
-- so management-review + custom-report queries see every closable module in
-- one union, not just the five original QMS records. Each module keeps its
-- own authoritative table; this MV is the read-only flat projection.
--
-- NOTE on columns the new modules don't carry natively:
--   * Risk     — no "priority" field. Mapped from risk_level with LOW/MEDIUM→
--                MEDIUM, HIGH→HIGH, CRITICAL→CRITICAL to keep the dashboard
--                priority filters meaningful.
--   * Recall   — no title; synthesised as "Recall of <product>" so dashboards
--                have a readable row label.
--   * APR      — no title; synthesised as "APR <product> <periodTo>".
--   * OOS/APR/Recall — no site_id yet (multi-site was Phase 3 #12 and is
--                only backfilled to CAPA/DEV/INC/CC/MC). NULL is fine for
--                now; the site filter degrades to "unassigned".
--
-- REFRESH MATERIALIZED VIEW does not allow DROP of a view that monthly /
-- dept_load depend on without CASCADE or DROP. Easier: drop and recreate all
-- three in one migration so the dependency chain stays consistent.

DROP MATERIALIZED VIEW IF EXISTS bi_qms_dept_load;
DROP MATERIALIZED VIEW IF EXISTS bi_qms_monthly;
DROP MATERIALIZED VIEW IF EXISTS bi_qms_records;

CREATE MATERIALIZED VIEW bi_qms_records AS
    SELECT 'CAPA'::text              AS record_type, id, record_number, title, status,
           priority, assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id,
           created_at, closed_date,
           EXTRACT(EPOCH FROM (COALESCE(closed_date::timestamp, NOW()) - created_at))/86400 AS days_open,
           site_id
      FROM qms_capa WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'DEVIATION', id, record_number, title, status, priority,
           assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id, created_at, closed_date,
           EXTRACT(EPOCH FROM (COALESCE(closed_date::timestamp, NOW()) - created_at))/86400,
           site_id
      FROM qms_deviation WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'INCIDENT', id, record_number, title, status, priority,
           assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id, created_at, closed_date,
           EXTRACT(EPOCH FROM (COALESCE(closed_date::timestamp, NOW()) - created_at))/86400,
           site_id
      FROM qms_incident WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'CHANGE_CONTROL', id, record_number, title, status, priority,
           assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id, created_at, closed_date,
           EXTRACT(EPOCH FROM (COALESCE(closed_date::timestamp, NOW()) - created_at))/86400,
           site_id
      FROM qms_change_control WHERE is_deleted = FALSE
    UNION ALL
    SELECT 'MARKET_COMPLAINT', id, record_number, title, status, priority,
           assigned_to_id, assigned_to_name, raised_by_id, raised_by_name,
           department, department_id, created_at, closed_date,
           EXTRACT(EPOCH FROM (COALESCE(closed_date::timestamp, NOW()) - created_at))/86400,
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
           created_by AS raised_by_id,  owner_name AS raised_by_name,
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

-- The "open" filter now has to cover the terminal status of the new modules
-- too: Risk → CLOSED, Recall → COMPLETED/TERMINATED, APR → CLOSED/REJECTED.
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

-- Phase 4 Stage 10C — longitudinal risk trending MV.
-- One row per (month, risk_level) across the active risk register so a
-- "risk posture over time" chart can draw without walking the review log
-- every render. Open risks only — CLOSED rows are historical and would
-- flatten the shape of the current register.
CREATE MATERIALIZED VIEW bi_risk_trending AS
    SELECT date_trunc('month', created_at)::date AS month,
           risk_level,
           COUNT(*) AS n,
           AVG(rpn)::numeric(10,2) AS avg_rpn,
           MAX(rpn) AS max_rpn
      FROM qms_risk
     WHERE is_deleted = FALSE
       AND status <> 'CLOSED'
     GROUP BY month, risk_level;

CREATE INDEX idx_bi_risk_trending_month ON bi_risk_trending (month);
CREATE INDEX idx_bi_risk_trending_level ON bi_risk_trending (risk_level);
