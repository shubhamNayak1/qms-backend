-- Phase 4 Stage 7B
--   1. CC number formally issued at QA review (not at submit) —
--      `issued_cc_number` + `issued_at` on qms_change_control.
--      The pre-issue identifier stays in `record_number` (a stable
--      row identifier that audit/log tables already snapshot). The
--      formal CC# is set once, on first transition into
--      PENDING_QA_REVIEW.
--   2. Deviation impact taxonomy — reuses the Phase 4 Stage 7A
--      Quality System × Subtype tables (qms_cc_quality_system +
--      qms_cc_subtype). Keeps one authoritative taxonomy across
--      CC + Deviation so the regulator doesn't see two parallel
--      lists for the same concept. Columns on qms_deviation
--      mirror the CC side.

ALTER TABLE qms_change_control
    ADD COLUMN IF NOT EXISTS issued_cc_number VARCHAR(30),
    ADD COLUMN IF NOT EXISTS issued_at        TIMESTAMP;

CREATE UNIQUE INDEX IF NOT EXISTS ux_cc_issued_cc_number
    ON qms_change_control (issued_cc_number)
    WHERE issued_cc_number IS NOT NULL;

ALTER TABLE qms_deviation
    ADD COLUMN IF NOT EXISTS quality_system_code  VARCHAR(40),
    ADD COLUMN IF NOT EXISTS impact_subtype_code  VARCHAR(60);
-- No FK on either column — same reasoning as Stage 7A: deactivating
-- a taxonomy code must not fail an old Deviation. The read side
-- resolves display names via a label-map lookup.
