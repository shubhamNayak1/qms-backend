-- Phase 4 Stage 7D — Deviation repeat-record linking + Critical QRM gate.
--
-- Repeat-record linking: pharma regulators count recurring deviations
-- against a site. The Initiator / HOD ties the new Deviation back to a
-- prior one (same product batch, same process area, same failure mode)
-- so investigations can escalate automatically on the 2nd or 3rd
-- recurrence. The fact row keeps the parent id + the parent record
-- number denormalised so cross-link UI never needs a second lookup.
--
-- QRM (Quality Risk Management) gate: every Critical deviation must
-- carry a QRM reference and outcome before closure. This is enforced
-- service-side in DeviationService.close(); the columns hold the QRM
-- document reference, its outcome narrative, and when it was completed
-- so the closure PDF can print the chain.

ALTER TABLE qms_deviation
  ADD COLUMN IF NOT EXISTS repeat_of_deviation_id     BIGINT,
  ADD COLUMN IF NOT EXISTS repeat_of_deviation_number VARCHAR(30),
  ADD COLUMN IF NOT EXISTS is_repeat                  BOOLEAN DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS qrm_required               BOOLEAN DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS qrm_reference              VARCHAR(100),
  ADD COLUMN IF NOT EXISTS qrm_outcome                TEXT,
  ADD COLUMN IF NOT EXISTS qrm_completed_at           TIMESTAMP;

-- Recurrence lookup goes through the product-batch / process-area pair,
-- so give those an index so the candidate-finder stays cheap.
CREATE INDEX IF NOT EXISTS idx_dev_product_batch
  ON qms_deviation (product_batch);
CREATE INDEX IF NOT EXISTS idx_dev_process_area
  ON qms_deviation (process_area);
-- Fast "which Deviations point back to me?" query.
CREATE INDEX IF NOT EXISTS idx_dev_repeat_parent
  ON qms_deviation (repeat_of_deviation_id)
  WHERE repeat_of_deviation_id IS NOT NULL;
