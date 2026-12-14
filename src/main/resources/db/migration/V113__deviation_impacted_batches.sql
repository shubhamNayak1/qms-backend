-- P1 · Batch-3 — Impacted batches block on Deviation.
--
-- qms_deviation currently carries a single product_batch VARCHAR(100)
-- that captures the primary batch under investigation. TRackQS expects
-- the investigator to list EVERY batch they screened for the same
-- excursion — a bulk packaging deviation often spans 10+ batches. A
-- single-line VARCHAR cannot carry that cleanly; a TEXT column with a
-- free-form CSV / newline list is enough for the reviewer's eye and
-- lets the full-text index pick up any individual batch cite.
--
-- No change to product_batch: it continues to carry the primary batch
-- so grids keep sorting on a single string.

ALTER TABLE qms_deviation
  ADD COLUMN IF NOT EXISTS impacted_batches TEXT;

COMMENT ON COLUMN qms_deviation.impacted_batches IS
  'P1 · Batch-3 — newline- or comma-separated list of all batches the '
  'investigator screened for the same excursion, filled during the '
  'Investigation Summary stage. product_batch stays authoritative for grids.';
