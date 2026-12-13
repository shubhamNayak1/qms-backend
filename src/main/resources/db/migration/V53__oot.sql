-- Phase 3 Block #2 — Out-of-Trend (OOT) statistical monitoring.
--
-- Two tables:
--   qms_oot_rule      One row per (product, test) with UCL / LCL /
--                     window_days + a flag for which comparison rule
--                     runs (SHEWHART_3SIGMA, NELSON_RUN8, CUSUM).
--   qms_oot_signal    One row per signal the evaluator fires. Links
--                     optionally to an OOS, Deviation or CAPA that
--                     was auto-raised (or manually linked) in response.

CREATE TABLE IF NOT EXISTS qms_oot_rule (
    id BIGSERIAL PRIMARY KEY,

    product_name   VARCHAR(200) NOT NULL,
    test_name      VARCHAR(200) NOT NULL,

    ucl            NUMERIC(16,6),   -- upper control limit
    lcl            NUMERIC(16,6),   -- lower control limit
    target_value   NUMERIC(16,6),

    window_days    INTEGER NOT NULL DEFAULT 90,
    rule_kind      VARCHAR(30) NOT NULL DEFAULT 'SHEWHART_3SIGMA'
        CHECK (rule_kind IN ('SHEWHART_3SIGMA','NELSON_RUN8','CUSUM','STATIC_LIMITS')),

    enabled        BOOLEAN NOT NULL DEFAULT TRUE,
    notes          TEXT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_oot_rule UNIQUE (product_name, test_name)
);

CREATE INDEX IF NOT EXISTS idx_oot_rule_enabled
    ON qms_oot_rule (enabled) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_oot_signal (
    id BIGSERIAL PRIMARY KEY,

    rule_id        BIGINT NOT NULL REFERENCES qms_oot_rule(id),
    product_name   VARCHAR(200) NOT NULL,
    test_name      VARCHAR(200) NOT NULL,
    batch_number   VARCHAR(80),
    sample_ref     VARCHAR(120),
    observed_value NUMERIC(16,6) NOT NULL,
    observed_at    TIMESTAMP NOT NULL,

    signal_kind    VARCHAR(30) NOT NULL
        CHECK (signal_kind IN ('ABOVE_UCL','BELOW_LCL','RUN_ABOVE_TARGET','RUN_BELOW_TARGET','CUSUM_DRIFT')),
    severity       VARCHAR(20) NOT NULL DEFAULT 'WARNING'
        CHECK (severity IN ('INFO','WARNING','CRITICAL')),

    narrative      TEXT,

    linked_oos_id        BIGINT,
    linked_deviation_id  BIGINT,
    linked_capa_id       BIGINT,

    acknowledged_at  TIMESTAMP,
    acknowledged_by  BIGINT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_oot_signal_rule_observed
    ON qms_oot_signal (rule_id, observed_at DESC) WHERE is_deleted = FALSE;

CREATE INDEX IF NOT EXISTS idx_oot_signal_unack
    ON qms_oot_signal (acknowledged_at) WHERE acknowledged_at IS NULL AND is_deleted = FALSE;
