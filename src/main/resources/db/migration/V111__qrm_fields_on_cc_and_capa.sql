-- Stage 15A (Batch-8) — QRM (Quality Risk Management) fields on CC + CAPA.
--
-- V88 shipped the QRM ladder on Deviation (qrm_required / qrm_reference /
-- qrm_outcome / qrm_completed_at). TRackQS wants the same linkage from
-- CC and CAPA so a risk assessment can be cited across the record's
-- lifecycle — the same QRM reference can underpin a CC and the
-- Deviation it triggered.
--
-- No separate QRM entity exists yet in the schema; the reference is a
-- free-text identifier (e.g. "QRM-2026-042") that the user types.
-- Future work: promote QRM to its own module. For now we just surface
-- the link and keep it searchable.

ALTER TABLE qms_change_control
  ADD COLUMN IF NOT EXISTS qrm_required     BOOLEAN DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS qrm_reference    VARCHAR(100),
  ADD COLUMN IF NOT EXISTS qrm_outcome      TEXT,
  ADD COLUMN IF NOT EXISTS qrm_completed_at TIMESTAMP;

ALTER TABLE qms_capa
  ADD COLUMN IF NOT EXISTS qrm_required     BOOLEAN DEFAULT FALSE,
  ADD COLUMN IF NOT EXISTS qrm_reference    VARCHAR(100),
  ADD COLUMN IF NOT EXISTS qrm_outcome      TEXT,
  ADD COLUMN IF NOT EXISTS qrm_completed_at TIMESTAMP;

-- Searching "where is QRM-2026-042 cited?" is a common auditor question,
-- so a plain index on the reference accelerates cross-record lookup.
CREATE INDEX IF NOT EXISTS idx_cc_qrm_reference
  ON qms_change_control (qrm_reference)
  WHERE qrm_reference IS NOT NULL;

CREATE INDEX IF NOT EXISTS idx_capa_qrm_reference
  ON qms_capa (qrm_reference)
  WHERE qrm_reference IS NOT NULL;
