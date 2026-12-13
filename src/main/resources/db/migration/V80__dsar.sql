-- Phase 4 Stage 5E — GDPR DSAR (Data Subject Access Request).
--
-- A subject (end-user) or their proxy files a request against the system;
-- a DPO-role user triages and fulfils it.
--
-- request_type:
--   ACCESS   — produce a bundle of everything the system holds about the
--              subject (owned records, authored comments, audit entries)
--   DELETE   — "right to erasure" — subject requests irreversible purge
--              where legally permitted (regulatory records usually
--              override this; the DPO documents the legal basis in
--              decision_notes)
--   RECTIFY  — subject disputes stored data accuracy; outcome is a
--              data-correction audit entry
--
-- status:
--   PENDING      → OPEN       (triaged)
--   OPEN         → IN_PROGRESS (work started)
--   IN_PROGRESS  → COMPLETED / REJECTED  (terminal)

CREATE TABLE IF NOT EXISTS qms_dsar_request (
    id                BIGSERIAL PRIMARY KEY,
    subject_user_id   BIGINT REFERENCES users(id),
    subject_name      VARCHAR(160),
    subject_email     VARCHAR(200),

    request_type      VARCHAR(10) NOT NULL
        CHECK (request_type IN ('ACCESS', 'DELETE', 'RECTIFY')),
    request_notes     TEXT,

    status            VARCHAR(15) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'OPEN', 'IN_PROGRESS', 'COMPLETED', 'REJECTED')),

    assigned_to_id    BIGINT REFERENCES users(id),
    decision_notes    TEXT,
    fulfilled_at      TIMESTAMP,
    export_storage_key VARCHAR(500),

    created_at        TIMESTAMP,
    updated_at        TIMESTAMP,
    created_by        VARCHAR(100),
    updated_by        VARCHAR(100),
    is_deleted        BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_dsar_status
    ON qms_dsar_request (status) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_dsar_subject
    ON qms_dsar_request (subject_user_id) WHERE is_deleted = FALSE;
