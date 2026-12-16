-- 2026-12-16 — Fix audit-column types on qms_known_device.
--
-- V72 created the table with `created_by BIGINT` / `updated_by BIGINT`.
-- Every other table in the schema (and BaseEntity.java) stores audit
-- authorship as a VARCHAR(100) username ("superadmin", "SYSTEM", etc.),
-- so Hibernate's INSERT bound a String to a BIGINT column and every
-- post-login device-record attempt blew up with:
--
--   ERROR: column "created_by" is of type bigint but expression is of
--          type character varying
--
-- The INSERT has never succeeded, so there are no real BIGINT values
-- in these columns to preserve — a plain ALTER COLUMN TYPE is safe.
-- The USING cast handles any stray rows just in case.

ALTER TABLE qms_known_device
    ALTER COLUMN created_by TYPE VARCHAR(100)
        USING created_by::VARCHAR(100);

ALTER TABLE qms_known_device
    ALTER COLUMN updated_by TYPE VARCHAR(100)
        USING updated_by::VARCHAR(100);
