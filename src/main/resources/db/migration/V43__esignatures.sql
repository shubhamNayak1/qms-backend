-- Phase 2 Block #11 — e-signatures for terminal workflow actions.
-- 21 CFR 11.200(a)(1)(ii): "Executed by two distinct identification components".
-- The first component is the active JWT session; this table captures the
-- second — a password re-entry at the moment of the action — alongside the
-- declared meaning of the signature and the record it was applied to.

CREATE TABLE IF NOT EXISTS qms_esignatures (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT NOT NULL,
    user_name       VARCHAR(160) NOT NULL,
    user_full_name  VARCHAR(200),
    record_type     VARCHAR(60)  NOT NULL,
    record_id       BIGINT NOT NULL,
    record_number   VARCHAR(64),
    action          VARCHAR(40)  NOT NULL,
    target_status   VARCHAR(60),
    meaning         VARCHAR(40)  NOT NULL
                      CHECK (meaning IN ('APPROVAL','REVIEW','AUTHORSHIP',
                                         'RESPONSIBILITY','VERIFICATION','REJECTION')),
    reason          TEXT,
    ip_address      VARCHAR(60),
    user_agent      VARCHAR(500),
    signed_at       TIMESTAMP NOT NULL DEFAULT NOW(),

    created_at      TIMESTAMP,
    updated_at      TIMESTAMP,
    created_by      BIGINT,
    updated_by      BIGINT,
    is_deleted      BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS ix_qesig_record
    ON qms_esignatures (record_type, record_id, signed_at DESC);
CREATE INDEX IF NOT EXISTS ix_qesig_user
    ON qms_esignatures (user_id, signed_at DESC);

COMMENT ON TABLE qms_esignatures IS
  'Immutable e-signature log. One row per Approve/Close/Reject/Verify event where a password challenge was passed.';
