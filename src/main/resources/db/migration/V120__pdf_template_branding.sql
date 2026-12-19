-- PDF templates: logo, designable header/footer, page numbers and watermark.
--
-- Until now a template held a cover title, one header line and one footer
-- line, and only the QMS summary export read it. Every PDF writer now draws
-- its page furniture from the template (see PdfTemplateDecorator), so the
-- template grows the settings an administrator needs to design it.

ALTER TABLE qms_pdf_template
    ADD COLUMN IF NOT EXISTS logo_data            TEXT,                                      -- data URL (PNG / JPEG)
    ADD COLUMN IF NOT EXISTS logo_position        VARCHAR(20)  NOT NULL DEFAULT 'HEADER_LEFT', -- NONE | HEADER_LEFT | HEADER_CENTER | HEADER_RIGHT
    ADD COLUMN IF NOT EXISTS logo_height          INTEGER      NOT NULL DEFAULT 28,           -- points
    ADD COLUMN IF NOT EXISTS header_left          VARCHAR(200),
    ADD COLUMN IF NOT EXISTS header_center        VARCHAR(200),
    ADD COLUMN IF NOT EXISTS header_right         VARCHAR(200),
    ADD COLUMN IF NOT EXISTS header_rule          BOOLEAN      NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS footer_left          VARCHAR(400),
    ADD COLUMN IF NOT EXISTS footer_center        VARCHAR(200),
    ADD COLUMN IF NOT EXISTS footer_right         VARCHAR(200),
    ADD COLUMN IF NOT EXISTS footer_rule          BOOLEAN      NOT NULL DEFAULT TRUE,
    ADD COLUMN IF NOT EXISTS page_number_position VARCHAR(20)  NOT NULL DEFAULT 'FOOTER_RIGHT', -- NONE | FOOTER_LEFT | FOOTER_CENTER | FOOTER_RIGHT | HEADER_RIGHT
    ADD COLUMN IF NOT EXISTS page_number_format   VARCHAR(40)  NOT NULL DEFAULT 'Page {n} of {total}',
    ADD COLUMN IF NOT EXISTS watermark_type       VARCHAR(20)  NOT NULL DEFAULT 'USER_STAMP', -- NONE | TEXT | LOGO | USER_STAMP
    ADD COLUMN IF NOT EXISTS watermark_text       VARCHAR(120),
    ADD COLUMN IF NOT EXISTS watermark_opacity    INTEGER      NOT NULL DEFAULT 18,           -- percent
    ADD COLUMN IF NOT EXISTS watermark_angle      INTEGER      NOT NULL DEFAULT 45,
    ADD COLUMN IF NOT EXISTS accent_color         VARCHAR(9)   NOT NULL DEFAULT '#1F4E79';

-- Carry the old single lines into the new slots.
UPDATE qms_pdf_template
   SET header_left  = COALESCE(header_left,  '{company}'),
       header_right = COALESCE(header_right, COALESCE(header_line, '{title}')),
       footer_left  = COALESCE(footer_left,  footer_line),
       footer_center = COALESCE(footer_center, 'Printed by {user} on {date}')
 WHERE header_left IS NULL;

-- Templates for the other PDF-producing areas.
INSERT INTO qms_pdf_template (module, cover_title, cover_subtitle, header_left, header_right, footer_left, footer_center, include_cover)
VALUES
    ('REPORTS', 'Report', 'Confidential — internal use only', '{company}', '{title}',
     'Generated via Baseras QMS. Do not distribute.', 'Printed by {user} on {date}', FALSE),
    ('MANAGEMENT_REVIEW', 'Management review', 'Confidential — internal use only', '{company}', 'Management review pack',
     'Generated via Baseras QMS. Do not distribute.', 'Printed by {user} on {date}', FALSE)
ON CONFLICT (module) DO NOTHING;
