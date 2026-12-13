-- Phase 4 Stage 9G — Admin-editable PDF template per QMS module.
--
-- One row per module (COMMON = site-wide fallback). An admin can
-- override the cover title, subtitle, footer and header line
-- without a redeploy; the existing Stage 6E / 9C PDF writers
-- read from here through PdfTemplateService.

CREATE TABLE IF NOT EXISTS qms_pdf_template (
    id BIGSERIAL PRIMARY KEY,

    module         VARCHAR(40)  NOT NULL,
    cover_title    VARCHAR(200),
    cover_subtitle VARCHAR(200),
    header_line    VARCHAR(200),
    footer_line    VARCHAR(400),
    include_cover  BOOLEAN NOT NULL DEFAULT FALSE,
    enabled        BOOLEAN NOT NULL DEFAULT TRUE,

    created_at   TIMESTAMP,
    updated_at   TIMESTAMP,
    created_by   BIGINT,
    updated_by   BIGINT,
    is_deleted   BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_pdf_template_module UNIQUE (module)
);

-- Baseline rows. Each one is a sane default; admin can rewrite.
-- The six rows here mirror the modules that already have PDF
-- exports. COMMON catches any other recordType (defensive).
INSERT INTO qms_pdf_template (module, cover_title, cover_subtitle, header_line, footer_line, include_cover) VALUES
    ('COMMON',           'Baseras QMS report',          'Confidential — internal use only', 'Baseras Tech Pvt Ltd · 21 CFR Part 11 compliant', 'Generated via Baseras QMS. Digitally signed records. Do not distribute.', FALSE),
    ('CAPA',             'CAPA — Corrective & Preventive Action', 'Confidential — internal use only', 'Baseras QMS · CAPA', 'Generated via Baseras QMS. 21 CFR Part 11 compliant. Do not distribute.', TRUE),
    ('DEVIATION',        'Deviation report',             'Confidential — internal use only', 'Baseras QMS · Deviation', 'Generated via Baseras QMS. 21 CFR Part 11 compliant. Do not distribute.', TRUE),
    ('INCIDENT',         'Incident report',              'Confidential — internal use only', 'Baseras QMS · Incident',  'Generated via Baseras QMS. 21 CFR Part 11 compliant. Do not distribute.', TRUE),
    ('CHANGE_CONTROL',   'Change Control report',        'Confidential — internal use only', 'Baseras QMS · Change Control', 'Generated via Baseras QMS. 21 CFR Part 11 compliant. Do not distribute.', TRUE),
    ('MARKET_COMPLAINT', 'Market Complaint report',      'Confidential — internal use only', 'Baseras QMS · Market Complaint', 'Generated via Baseras QMS. 21 CFR Part 11 compliant. Do not distribute.', TRUE)
ON CONFLICT (module) DO NOTHING;
