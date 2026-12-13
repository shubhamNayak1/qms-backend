-- Phase 3 Block #11 — WebAuthn/FIDO2 credential registry.
--
-- qms_webauthn_credential   one row per registered authenticator. A
--                           user may register multiple (laptop
--                           TouchID + YubiKey). Signing counter is
--                           kept here and bumped on every successful
--                           assertion so cloned authenticators are
--                           rejected.
-- qms_webauthn_challenge    short-lived nonce issued at /begin and
--                           cleared at /finish. One row per in-flight
--                           ceremony. Challenges older than 5 min are
--                           invalidated at read time.

CREATE TABLE IF NOT EXISTS qms_webauthn_credential (
    id BIGSERIAL PRIMARY KEY,
    user_id        BIGINT NOT NULL REFERENCES users(id),

    credential_id  VARCHAR(400) NOT NULL UNIQUE,     -- base64url
    public_key     TEXT NOT NULL,                     -- base64url COSE key
    sign_count     BIGINT NOT NULL DEFAULT 0,
    aaguid         VARCHAR(80),
    attestation_fmt VARCHAR(40),
    transports     VARCHAR(200),                       -- csv of 'usb','nfc','ble','internal','hybrid'
    label          VARCHAR(120),                       -- user-set nickname

    last_used_at   TIMESTAMP,
    disabled       BOOLEAN NOT NULL DEFAULT FALSE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_webauthn_user
    ON qms_webauthn_credential (user_id) WHERE is_deleted = FALSE AND disabled = FALSE;

CREATE TABLE IF NOT EXISTS qms_webauthn_challenge (
    id BIGSERIAL PRIMARY KEY,
    user_id        BIGINT NOT NULL REFERENCES users(id),

    challenge      VARCHAR(200) NOT NULL UNIQUE,       -- base64url
    purpose        VARCHAR(20)  NOT NULL
        CHECK (purpose IN ('REGISTER','AUTHENTICATE','ESIGN')),
    tie_to_record_type VARCHAR(30),
    tie_to_record_id   BIGINT,
    issued_at      TIMESTAMP NOT NULL,
    expires_at     TIMESTAMP NOT NULL,
    consumed       BOOLEAN NOT NULL DEFAULT FALSE,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_webauthn_challenge_user
    ON qms_webauthn_challenge (user_id, consumed) WHERE is_deleted = FALSE;
