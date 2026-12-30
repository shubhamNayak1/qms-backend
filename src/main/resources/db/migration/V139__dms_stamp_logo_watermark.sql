-- Stamp picture, company logo and watermark are three separate things.
-- The column stamp_logo keeps the company logo; the defaults leave the pages as they were.
ALTER TABLE dms_settings
    ADD COLUMN IF NOT EXISTS stamp_picture      TEXT,
    ADD COLUMN IF NOT EXISTS logo_position      VARCHAR(10)  NOT NULL DEFAULT 'LEFT',
    ADD COLUMN IF NOT EXISTS logo_height        INTEGER      NOT NULL DEFAULT 26,
    ADD COLUMN IF NOT EXISTS watermark_type     VARCHAR(10)  NOT NULL DEFAULT 'NONE',
    ADD COLUMN IF NOT EXISTS watermark_text     VARCHAR(120),
    ADD COLUMN IF NOT EXISTS watermark_strength INTEGER      NOT NULL DEFAULT 18,
    ADD COLUMN IF NOT EXISTS watermark_angle    INTEGER      NOT NULL DEFAULT 45;
