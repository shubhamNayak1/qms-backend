-- Phase 3 Block #13 — mobile companion: device registry.
--
-- qms_mobile_device   per-install device token for push notifications.
--                     A user may have several (phone + tablet). We key
--                     by (user_id, device_id) and store the current
--                     token, so a reinstall quietly rotates the token
--                     without duplicating the device.

CREATE TABLE IF NOT EXISTS qms_mobile_device (
    id BIGSERIAL PRIMARY KEY,
    user_id      BIGINT NOT NULL REFERENCES users(id),

    device_id    VARCHAR(120) NOT NULL,     -- stable per install, from the OS
    platform     VARCHAR(20) NOT NULL
        CHECK (platform IN ('IOS','ANDROID','WEB')),
    push_token   TEXT NOT NULL,              -- APNs / FCM / Web Push
    app_version  VARCHAR(30),
    os_version   VARCHAR(30),
    locale       VARCHAR(20),
    last_seen_at TIMESTAMP,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_mobile_user_device UNIQUE (user_id, device_id)
);

CREATE INDEX IF NOT EXISTS idx_mobile_user
    ON qms_mobile_device (user_id) WHERE is_deleted = FALSE;
