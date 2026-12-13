-- Phase 4 Stage 8L — SMTP relay configuration (admin UI).
--
-- A single-row configuration table — qms_smtp_config.id = 1 is the
-- live row. Storing in the DB rather than application.yml lets an
-- admin rotate credentials without a redeploy and gives a clean
-- surface for the Admin > SMTP tab.
--
-- The current SmtpEmailSender still reads qms.email.smtp.* from
-- application.yml; a follow-up batch wires it to this row at runtime.
-- For now this table + its /test-send endpoint cover the operator
-- workflow of "I pasted a new password, does it still work?"
-- without anyone needing shell access to the server.

CREATE TABLE IF NOT EXISTS qms_smtp_config (
    id              BIGSERIAL  PRIMARY KEY,
    host            VARCHAR(255),
    port            INTEGER,
    username        VARCHAR(255),
    -- AES-GCM ciphertext (base64) of the SMTP password. Never logged.
    -- Decryption key comes from the QMS_SECRET_KEY env var; absent
    -- key disables both encrypt and decrypt (the Admin UI warns).
    password_enc    TEXT,
    from_address    VARCHAR(255),
    from_name       VARCHAR(255),
    use_auth        BOOLEAN NOT NULL DEFAULT TRUE,
    use_starttls    BOOLEAN NOT NULL DEFAULT TRUE,
    use_ssl         BOOLEAN NOT NULL DEFAULT FALSE,
    is_active       BOOLEAN NOT NULL DEFAULT FALSE,
    last_test_at    TIMESTAMP,
    last_test_result VARCHAR(400),
    updated_at      TIMESTAMP,
    updated_by      VARCHAR(150)
);

COMMENT ON TABLE qms_smtp_config IS
    'Phase 4 Stage 8L — SMTP relay configuration (single row, id = 1)';
COMMENT ON COLUMN qms_smtp_config.password_enc IS
    'AES-GCM ciphertext, base64. Requires QMS_SECRET_KEY env var.';
