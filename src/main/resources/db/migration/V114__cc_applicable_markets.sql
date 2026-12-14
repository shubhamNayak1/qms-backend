-- P1 · Batch-5 — Applicable markets multi-select on Change Control.
--
-- TRackQS exposes a conditional multi-select of target markets (US,
-- Europe, Japan, China, Brazil, Mexico, ...) when the CC subtype is
-- "Product Components" (per V85 taxonomy). The spec says US / Europe
-- / Japan / China / Brazil / Mexico; the column is a CSV TEXT so
-- Baseras can extend it administratively without a schema change.
--
-- `market_details` (free-text) stays; this is the structured companion.

ALTER TABLE qms_change_control
  ADD COLUMN IF NOT EXISTS applicable_markets TEXT;

COMMENT ON COLUMN qms_change_control.applicable_markets IS
  'P1 · Batch-5 — CSV of market codes (US, EU, JP, CN, BR, MX, ...). '
  'Rendered as a multi-select on the Create / Draft form only when '
  'cc_subtype_code resolves to the "Product Components" family.';
