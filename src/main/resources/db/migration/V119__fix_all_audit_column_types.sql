-- 2026-12-16 — Fix audit-column types across 50 tables.
--
-- V118 fixed qms_known_device. Scanning every migration revealed the same
-- copy-pasted mistake on 50 more tables: `created_by` / `updated_by`
-- declared BIGINT when BaseEntity (and every correctly-typed table)
-- treats them as VARCHAR(100) usernames. Every Hibernate flush fails:
--   ERROR: column "created_by" is of type bigint but expression is of
--          type character varying
--
-- First attempt (same V119) tripped over a view dependency:
--   rule _RETURN on materialized view bi_qms_records depends on column
--   "created_by" — qms_risk.created_by is projected as "raised_by_id"
--   in the bi_qms_records MV (V105), which locks the column at BIGINT.
--
-- Fix: DROP the three BI materialized views that could depend on any
-- altered column, run the ALTERs, then re-create the views. The RISK
-- row in bi_qms_records had been using `created_by AS raised_by_id`
-- which was already semantically wrong (created_by is a username, not
-- a user id) — recreate with `NULL::bigint AS raised_by_id` to match
-- the RECALL / APR rows that have no natural raiser either.

-- ───────────────────────────────────────────────────────────────
-- 1. Drop dependents.
-- ───────────────────────────────────────────────────────────────
DROP MATERIALIZED VIEW IF EXISTS bi_qms_dept_load;
DROP MATERIALIZED VIEW IF EXISTS bi_qms_monthly;
DROP MATERIALIZED VIEW IF EXISTS bi_qms_records;

-- ───────────────────────────────────────────────────────────────
-- 2. Alter every affected table's audit columns BIGINT → VARCHAR(100).
--    Done with a DO block so a missing table (never provisioned on
--    this deployment) does not abort the migration.
-- ───────────────────────────────────────────────────────────────
DO $$
DECLARE
    t TEXT;
    bad_tables TEXT[] := ARRAY[
        'email_templates',
        'lms_role_requirement',
        'lms_user_requirement',
        'notification_prefs',
        'qms_apr',
        'qms_cc_document_links',
        'qms_custom_field_definition',
        'qms_custom_field_value',
        'qms_equipment',
        'qms_equipment_event',
        'qms_erp_connector',
        'qms_esignatures',
        'qms_feature_flag',
        'qms_feature_flag_change',
        'qms_field_help',
        'qms_field_visibility',
        'qms_integration_connector',
        'qms_integration_message',
        'qms_ip_whitelist',
        'qms_management_review',
        'qms_migration_job',
        'qms_migration_row',
        'qms_mobile_device',
        'qms_oos',
        'qms_oot_rule',
        'qms_oot_signal',
        'qms_pdf_template',
        'qms_recall',
        'qms_recall_batch',
        'qms_recall_notice',
        'qms_record_change_log',
        'qms_record_comments',
        'qms_report_subscription',
        'qms_report_subscription_run',
        'qms_risk',
        'qms_risk_control',
        'qms_risk_review',
        'qms_security_setting',
        'qms_site',
        'qms_supplier',
        'qms_supplier_qualification',
        'qms_totp_credential',
        'qms_totp_recovery_code',
        'qms_webauthn_challenge',
        'qms_webauthn_credential',
        'qms_workflow_definition',
        'qms_workflow_transition',
        'scheduled_report_runs',
        'scheduled_reports',
        'user_sessions'
    ];
BEGIN
    FOREACH t IN ARRAY bad_tables LOOP
        IF EXISTS (SELECT 1 FROM information_schema.tables
                    WHERE table_name = t AND table_schema = 'public') THEN
            IF EXISTS (SELECT 1 FROM information_schema.columns
                        WHERE table_name = t AND column_name = 'created_by'
                          AND data_type = 'bigint') THEN
                EXECUTE format(
                    'ALTER TABLE %I ALTER COLUMN created_by TYPE VARCHAR(100) USING created_by::VARCHAR(100)',
                    t);
            END IF;
            IF EXISTS (SELECT 1 FROM information_schema.columns
                        WHERE table_name = t AND column_name = 'updated_by'
                          AND data_type = 'bigint') THEN
                EXECUTE format(
                    'ALTER TABLE %I ALTER COLUMN updated_by TYPE VARCHAR(100) USING updated_by::VARCHAR(100)',
                    t);
            END IF;
        END IF;
    END LOOP;
END $$;

-- ───────────────────────────────────────────────────────────────
-- 3. Recreate the three BI materialized views that depended on the
--    now-altered columns. Verbatim copy of V105, except RISK row's
--    raised_by_id is NULL::bigint (was `created_by` — a username, not
--    an id, so the old projection was semantically broken anyway).
-- ───────────────────────────────────────────────────────────────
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
