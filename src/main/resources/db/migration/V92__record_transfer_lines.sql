-- Phase 4 Stage 7J — per-record Transfer-Records audit trail.
--
-- The aggregate qms_record_transfer row carries "how many records
-- moved" counts; regulators also want a line-level trail per
-- affected record so an auditor can answer "on this specific
-- Deviation, who was assignee before, who after, when, and why".
--
-- Each row names the concrete record (type + id + record_number
-- for cross-link UI) plus the previous assignee snapshot captured
-- BEFORE the bulk UPDATE, and the parent transfer id.

CREATE TABLE IF NOT EXISTS qms_record_transfer_line (
    id                      BIGSERIAL PRIMARY KEY,
    transfer_id             BIGINT       NOT NULL,
    record_type             VARCHAR(30)  NOT NULL,
    record_id               BIGINT       NOT NULL,
    record_number           VARCHAR(30),
    previous_assignee_id    BIGINT,
    previous_assignee_name  VARCHAR(150),
    new_assignee_id         BIGINT       NOT NULL,
    new_assignee_name       VARCHAR(150),
    previous_status         VARCHAR(40),
    moved_at                TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    is_deleted              BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX IF NOT EXISTS idx_rtl_transfer
  ON qms_record_transfer_line (transfer_id);
CREATE INDEX IF NOT EXISTS idx_rtl_record
  ON qms_record_transfer_line (record_type, record_id);
