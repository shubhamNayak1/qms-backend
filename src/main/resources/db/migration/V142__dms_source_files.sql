-- A Word, Excel, PowerPoint or picture file needs a PDF before it goes to review. The PDF becomes
-- the file of the document; the file it was made from stays with it as its source.
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS source_storage_key VARCHAR(1000);
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS source_filename    VARCHAR(255);
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS source_mime_type   VARCHAR(100);
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS source_size_bytes  BIGINT;
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS source_checksum    VARCHAR(64);
