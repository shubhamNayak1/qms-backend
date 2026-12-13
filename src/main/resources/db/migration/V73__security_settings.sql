-- Phase 4 Stage 3D — Admin-tunable security settings.
--
-- Single-row style: one row per setting_key (UNIQUE). The
-- defaults applied by SecuritySettingsService.get() if a row
-- is absent are:
--   failed_login_lockout_threshold    5
--   failed_login_lockout_minutes      15
--   captcha_after_failed_attempts     3
--   password_expiry_days              90
--   password_expiry_warn_days         7
--   min_username_length               4
--   session_idle_minutes              30

CREATE TABLE IF NOT EXISTS qms_security_setting (
    id BIGSERIAL PRIMARY KEY,
    setting_key   VARCHAR(80)  NOT NULL UNIQUE,
    setting_value VARCHAR(200) NOT NULL,
    label         VARCHAR(200),
    description   TEXT,
    updated_by_id BIGINT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);
