-- Phase 4 Stage 11 — Custom report builder.
--
-- Users compose a report over bi_qms_records by picking columns,
-- chaining filters (field × operator × value), choosing group-by and
-- sort, and giving it a name. The definition is stored as JSON; the
-- backend compiles it against a strict allow-list of columns and
-- operators — no raw SQL ever reaches the DB from user input, and
-- every value is bound as a parameter.
--
-- Saved reports can be run on demand (download XLSX/CSV) or wired
-- into the Stage 10D subscription scheduler via report_kind
-- 'SAVED_REPORT' + saved_report_id. Every save / run / delete is
-- captured by the QMS audit log via the service layer.

CREATE TABLE IF NOT EXISTS qms_saved_report (
    id BIGSERIAL PRIMARY KEY,

    name          VARCHAR(160) NOT NULL,
    description   TEXT,

    -- Owner. SUPER_ADMIN sees all; everyone else sees their own.
    owner_id      BIGINT NOT NULL,

    -- Share flag: when TRUE, visible to any authenticated user with
    -- MOD_REPORTS. The owner still controls edit / delete.
    shared        BOOLEAN NOT NULL DEFAULT FALSE,

    -- The report definition. Shape (validated server-side):
    --   {
    --     "columns":  ["record_type","record_number","title","status",
    --                  "priority","department","assigned_to_name",
    --                  "created_at","closed_date","days_open"],
    --     "filters":  [
    --        { "field": "record_type", "op": "IN",       "values": ["CAPA","DEVIATION"] },
    --        { "field": "status",      "op": "NOT_IN",   "values": ["CLOSED"] },
    --        { "field": "created_at",  "op": "GTE",      "value":  "2026-01-01" }
    --     ],
    --     "sort":     [ { "field": "created_at", "dir": "DESC" } ],
    --     "limit":    5000
    --   }
    -- Stored as TEXT (not JSONB) so Hibernate binds it as a plain
    -- string literal. We never do JSON operators on the column; the
    -- compiler reads the full blob and parses it in Java.
    definition    TEXT NOT NULL,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    VARCHAR(100),
    updated_by    VARCHAR(100),
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_saved_report_owner   ON qms_saved_report (owner_id) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_saved_report_shared  ON qms_saved_report (shared)   WHERE is_deleted = FALSE AND shared = TRUE;

-- Extend the subscription table so a scheduler run can target a
-- user's saved report. A SAVED_REPORT subscription MUST point at a
-- saved_report_id; QMS_LOG/QMS_SUMMARY/MGMT_REVIEW ignore it.
ALTER TABLE qms_report_subscription
    DROP CONSTRAINT IF EXISTS qms_report_subscription_report_kind_check;
ALTER TABLE qms_report_subscription
    ADD  CONSTRAINT qms_report_subscription_report_kind_check
         CHECK (report_kind IN ('QMS_LOG','QMS_SUMMARY','MGMT_REVIEW','SAVED_REPORT'));

ALTER TABLE qms_report_subscription
    ADD COLUMN IF NOT EXISTS saved_report_id BIGINT;

-- Loose FK via trigger-free design: we just sanity-check on insert in the service.
-- (A hard FK would force cascading deletes we don't want — a deleted saved
-- report should disable the subscription, not drop its run history.)
