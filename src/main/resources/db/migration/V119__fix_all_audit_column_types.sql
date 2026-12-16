-- 2026-12-16 — Fix audit-column types across 50 tables.
--
-- V118 fixed qms_known_device. Scanning the full migration history
-- revealed the same copy-pasted mistake on 50 more tables: `created_by`
-- and `updated_by` were declared BIGINT when BaseEntity (and every
-- correctly-typed table) treats them as VARCHAR(100) usernames.
--
-- Every attempt by Hibernate to flush an audited entity on one of these
-- tables fails with:
--   ERROR: column "created_by" is of type bigint but expression is of
--          type character varying
-- which has been breaking login (device registration, record-change-log
-- insert) and will break any write to any of these tables.
--
-- Fix: ALTER COLUMN TYPE across every affected table in one migration.
-- Done with a DO block so a missing table (never provisioned on this
-- deployment) does not abort the migration.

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
            -- created_by
            IF EXISTS (SELECT 1 FROM information_schema.columns
                        WHERE table_name = t AND column_name = 'created_by'
                          AND data_type = 'bigint') THEN
                EXECUTE format(
                    'ALTER TABLE %I ALTER COLUMN created_by TYPE VARCHAR(100) USING created_by::VARCHAR(100)',
                    t);
            END IF;
            -- updated_by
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
