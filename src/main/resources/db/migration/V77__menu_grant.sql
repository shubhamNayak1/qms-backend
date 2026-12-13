-- Phase 4 Stage 4 / Block #4 — Menu gating.
--
-- A menu item is visible if at least one qms_menu_grant row matches the
-- user. Union semantics across the user's roles + any user-level grant.
--
-- grant_type: ROLE   → target_id = roles.id
--             USER   → target_id = users.id
--             SITE   → target_id = qms_site.id   (visible if user has any grant on that site)
--
-- A row with visible = FALSE is a *deny* (used to hide a menu item for a
-- specific user even when their role would otherwise show it).

CREATE TABLE IF NOT EXISTS qms_menu_grant (
    id          BIGSERIAL PRIMARY KEY,
    menu_key    VARCHAR(80)  NOT NULL,
    grant_type  VARCHAR(10)  NOT NULL
        CHECK (grant_type IN ('ROLE', 'USER', 'SITE')),
    target_id   BIGINT NOT NULL,
    visible     BOOLEAN NOT NULL DEFAULT TRUE,

    created_at  TIMESTAMP,
    updated_at  TIMESTAMP,
    created_by  VARCHAR(100),
    updated_by  VARCHAR(100),
    is_deleted  BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_menu_grant UNIQUE (menu_key, grant_type, target_id)
);

CREATE INDEX IF NOT EXISTS idx_menu_grant_key_type
    ON qms_menu_grant (menu_key, grant_type, target_id)
    WHERE is_deleted = FALSE;
