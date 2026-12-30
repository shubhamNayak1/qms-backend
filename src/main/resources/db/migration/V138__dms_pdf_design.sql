-- The PDF design on documents: an approval page in front, and header and footer on every page.
-- The stored files are not touched; the design is added when a document is read, downloaded or copied.
ALTER TABLE dms_types
    ADD COLUMN IF NOT EXISTS approval_page BOOLEAN NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS page_design   BOOLEAN NOT NULL DEFAULT FALSE,
    -- Headings a document written in the application starts with, one per line.
    ADD COLUMN IF NOT EXISTS outline       TEXT;
-- Standards and manuals made by others keep their own first page.
UPDATE dms_types SET approval_page = FALSE WHERE external;
UPDATE dms_types SET outline = E'Purpose\nScope\nResponsibilities\nDefinitions\nProcedure\nReferences' WHERE code = 'SOP' AND outline IS NULL;

-- Documents written in the application. Every saved text stays, the newest one counts.
ALTER TABLE dms_documents ADD COLUMN IF NOT EXISTS written BOOLEAN NOT NULL DEFAULT FALSE;
CREATE TABLE IF NOT EXISTS dms_written_texts (
    id            BIGSERIAL PRIMARY KEY,
    document_id   BIGINT       NOT NULL REFERENCES dms_documents (id),
    revision      INTEGER      NOT NULL,
    sections      TEXT         NOT NULL,
    saved_by_name VARCHAR(150) NOT NULL,
    saved_at      TIMESTAMP    NOT NULL,
    UNIQUE (document_id, revision)
);
