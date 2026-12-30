-- DMS has one company logo, on pages with and without a header. It used to be in the PDF design of DMS, too.

-- Without a logo of its own, DMS shows the one of the PDF templates in the header: it stays where it is.
UPDATE dms_settings s
SET    logo_position = replace(t.logo_position, 'HEADER_', ''), logo_height = t.logo_height
FROM  (SELECT logo_position, logo_height FROM qms_pdf_template
       WHERE  module IN ('DOCUMENTS', 'COMMON') AND enabled AND NOT is_deleted
       ORDER  BY CASE module WHEN 'DOCUMENTS' THEN 0 ELSE 1 END LIMIT 1) t
WHERE  s.stamp_logo IS NULL AND t.logo_position IN ('NONE', 'HEADER_LEFT', 'HEADER_CENTER', 'HEADER_RIGHT') AND t.logo_height BETWEEN 12 AND 48;

-- The logo in the PDF design of DMS becomes the company logo.
UPDATE dms_settings s
SET    stamp_logo = t.logo_data, logo_position = replace(t.logo_position, 'HEADER_', ''), logo_height = t.logo_height
FROM   qms_pdf_template t
WHERE  t.module = 'DOCUMENTS' AND t.enabled AND NOT t.is_deleted
  AND  t.logo_data ~ '^data:image/(png|jpeg);base64,[A-Za-z0-9+/=]+$'
  AND  t.logo_position IN ('NONE', 'HEADER_LEFT', 'HEADER_CENTER', 'HEADER_RIGHT') AND t.logo_height BETWEEN 12 AND 48;
