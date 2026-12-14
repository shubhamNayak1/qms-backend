-- P1 · Batch-7 — Explicit reference fields + Area-Incharge investigation flag.
--
-- qms_deviation today lumps every citation into product_batch (VARCHAR
-- 100) plus a free-text investigation summary. TRackQS asks for four
-- discrete reference fields so a regulator can grep each dimension:
--
--   • batch_number     — the specific manufacturing batch (DEV may name
--                        several; the primary stays in product_batch,
--                        the rest flow into impacted_batches from V113).
--   • ar_number        — Analytical Record (QC's lab traceability).
--   • equipment_no     — equipment / asset tag the deviation occurred on.
--   • document_no      — SOP / procedure / specification cited.
--
-- investigation_required is set by the Area Incharge at AREA_INCHARGE_REVIEW
-- (previously the flag lived at QA stage, forcing the investigator to
-- backtrack when QA realised an investigation was needed).

ALTER TABLE qms_deviation
  ADD COLUMN IF NOT EXISTS batch_number           VARCHAR(100),
  ADD COLUMN IF NOT EXISTS ar_number              VARCHAR(100),
  ADD COLUMN IF NOT EXISTS equipment_no           VARCHAR(100),
  ADD COLUMN IF NOT EXISTS document_no            VARCHAR(100),
  ADD COLUMN IF NOT EXISTS investigation_required BOOLEAN DEFAULT NULL;

COMMENT ON COLUMN qms_deviation.batch_number           IS 'P1 · Batch-7 — primary batch citation (companion to product_batch).';
COMMENT ON COLUMN qms_deviation.ar_number              IS 'P1 · Batch-7 — Analytical Record (QC lab).';
COMMENT ON COLUMN qms_deviation.equipment_no           IS 'P1 · Batch-7 — equipment / asset tag.';
COMMENT ON COLUMN qms_deviation.document_no            IS 'P1 · Batch-7 — SOP / specification cited.';
COMMENT ON COLUMN qms_deviation.investigation_required IS 'P1 · Batch-7 — Area Incharge’s call on whether a full investigation is required.';
