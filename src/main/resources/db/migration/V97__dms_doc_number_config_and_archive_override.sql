-- Phase 4 Stage 8G —
--   UR-11  Configurable document-number prefix per category.
--   UR-08  Explicit archived-version access override log.
--
-- UR-11 — the doc-number generator previously hard-coded
--        DOC-<CAT>-yyyyMM-NNNN. SOPs may want BAS/SOP/2026-0001 or
--        similar per customer / plant. A one-row-per-category config
--        table keeps the generator stateless and lets admins edit
--        prefixes without a code change.
--
-- UR-08 — downloading a SUPERSEDED / OBSOLETE / WITHDRAWN version is
--        normally refused; QA / Super-Admin may need it for audits.
--        A dedicated override log records who pulled which archived
--        copy, why, and when. qms_dms_archived_download_log keeps the
--        trail out of the busier qms_document_download_log table.

CREATE TABLE IF NOT EXISTS qms_dms_doc_number_config (
    id             BIGSERIAL  PRIMARY KEY,
    category       VARCHAR(40) NOT NULL UNIQUE,  -- DocumentCategory enum name
    prefix         VARCHAR(32) NOT NULL,
    date_pattern   VARCHAR(16) NOT NULL DEFAULT 'yyyyMM',
    sequence_width INTEGER     NOT NULL DEFAULT 4 CHECK (sequence_width BETWEEN 2 AND 8),
    separator      VARCHAR(4)  NOT NULL DEFAULT '-',
    created_at     TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP,
    updated_by     VARCHAR(150)
);

COMMENT ON TABLE qms_dms_doc_number_config IS
    'Phase 4 Stage 8G (UR-11) — per-category prefix / pattern for new doc-numbers';

CREATE TABLE IF NOT EXISTS qms_dms_archived_download_log (
    id              BIGSERIAL  PRIMARY KEY,
    document_id     BIGINT     NOT NULL,
    doc_number      VARCHAR(80) NOT NULL,
    version         VARCHAR(16),
    status          VARCHAR(30) NOT NULL,           -- SUPERSEDED / OBSOLETE / WITHDRAWN at the moment of pull
    user_id         BIGINT,
    username        VARCHAR(150) NOT NULL,
    reason          TEXT        NOT NULL,           -- mandatory audit reason
    ip_address      VARCHAR(64),
    user_agent      VARCHAR(500),
    signature_id    BIGINT,                         -- link to qms_esignatures row (REOPEN-shaped attestation)
    downloaded_at   TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_archived_dl_document ON qms_dms_archived_download_log (document_id);
CREATE INDEX IF NOT EXISTS idx_archived_dl_user     ON qms_dms_archived_download_log (user_id, downloaded_at);

COMMENT ON TABLE qms_dms_archived_download_log IS
    'Phase 4 Stage 8G (UR-08) — audit log of admin overrides on superseded / obsolete / withdrawn documents';
