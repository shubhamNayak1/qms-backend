-- Day-3 batch (Phase 1 easy wins) — new fields on three QMS modules.
--
-- 1. Deviation gains three fields aligned with TRACKQS parity:
--      shift              — General / First / Second / Night
--      mode_of_intimation — Verbal / Email / Telephonic
--      observation_date   — when the observation actually happened
--                           (service-layer 24h-past validation enforces
--                            that it cannot be more than 24 hours older
--                            than record creation time per Searle feedback).
--
-- 2. CAPA gains three identification fields pharma QA expects on every
--    corrective-action record:
--      reference_document_no — SOP / protocol / spec the action traces back to
--      product_name          — product the action protects
--      batch_number          — specific batch if applicable (nullable)
--
-- 3. Change Control gains a category switch plus Temporary-only sub-fields:
--      change_category            — Permanent / Temporary
--      temporary_period_days      — duration the temp change is in effect
--      temporary_batches_affected — how many batches the temp change applies to
--    Both sub-fields are nullable; frontend only shows them when Temporary
--    is selected.

ALTER TABLE qms_deviation ADD COLUMN IF NOT EXISTS shift                  VARCHAR(20);
ALTER TABLE qms_deviation ADD COLUMN IF NOT EXISTS mode_of_intimation     VARCHAR(30);
ALTER TABLE qms_deviation ADD COLUMN IF NOT EXISTS observation_date       TIMESTAMP;

ALTER TABLE qms_capa      ADD COLUMN IF NOT EXISTS reference_document_no  VARCHAR(100);
ALTER TABLE qms_capa      ADD COLUMN IF NOT EXISTS product_name           VARCHAR(255);
ALTER TABLE qms_capa      ADD COLUMN IF NOT EXISTS batch_number           VARCHAR(100);

ALTER TABLE qms_change_control ADD COLUMN IF NOT EXISTS change_category            VARCHAR(30);
ALTER TABLE qms_change_control ADD COLUMN IF NOT EXISTS temporary_period_days      INTEGER;
ALTER TABLE qms_change_control ADD COLUMN IF NOT EXISTS temporary_batches_affected INTEGER;
