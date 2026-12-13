-- Phase 3 Block #14 — BI / analytics layer.
--
-- Materialized views that Metabase / Superset point at. One flat row
-- per QMS record across every module, plus aggregates that are too
-- expensive to compute on every dashboard load. Refreshed on a
-- schedule by BiRefreshRunner.

CREATE MATERIALIZED VIEW IF NOT EXISTS bi_qms_records AS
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
      FROM qms_market_complaint WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_bi_records_type   ON bi_qms_records (record_type);
CREATE INDEX IF NOT EXISTS idx_bi_records_status ON bi_qms_records (status);
CREATE INDEX IF NOT EXISTS idx_bi_records_dept   ON bi_qms_records (department_id);
CREATE INDEX IF NOT EXISTS idx_bi_records_site   ON bi_qms_records (site_id);
CREATE INDEX IF NOT EXISTS idx_bi_records_opened ON bi_qms_records (created_at);

-- Monthly roll-up — one row per (record_type, month) pair.
CREATE MATERIALIZED VIEW IF NOT EXISTS bi_qms_monthly AS
    SELECT record_type,
           date_trunc('month', created_at)::date AS month,
           status,
           site_id,
           COUNT(*) AS n,
           AVG(days_open) AS avg_days_open
      FROM bi_qms_records
     GROUP BY record_type, month, status, site_id;

CREATE INDEX IF NOT EXISTS idx_bi_monthly_month ON bi_qms_monthly (month);
CREATE INDEX IF NOT EXISTS idx_bi_monthly_type  ON bi_qms_monthly (record_type);

-- Per-dept load — open count & p95 age for an on-time snapshot.
CREATE MATERIALIZED VIEW IF NOT EXISTS bi_qms_dept_load AS
    SELECT COALESCE(department_id, 0) AS department_id,
           record_type,
           COUNT(*) FILTER (WHERE status NOT IN ('CLOSED','REJECTED','EFFECTIVENESS_VERIFIED')) AS open_count,
           PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY days_open) AS p95_days_open,
           AVG(days_open) AS avg_days_open
      FROM bi_qms_records
     GROUP BY department_id, record_type;
