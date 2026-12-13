-- Phase 2 Block #5: per-role dashboard tile visibility
--
-- Each row holds the list of tile keys HIDDEN for that role. We model
-- "hidden" rather than "visible" so a tile added in a later release
-- appears by default — no admin action needed to light it up.
--
-- role_name is the enum value from app_roles; a missing row means
-- "show every tile" (default for every role until an admin hides
-- something). SUPER_ADMIN never consults this table.

-- hidden_tiles kept as TEXT (holding a JSON string) rather than JSONB so
-- the JPA entity can map it directly to a String without an
-- AttributeConverter / hibernate-types dep. The CHECK enforces the
-- payload is at least a valid JSON array.
CREATE TABLE IF NOT EXISTS dashboard_tile_visibility (
    role_name     VARCHAR(50) PRIMARY KEY,
    hidden_tiles  TEXT        NOT NULL DEFAULT '[]'
        CHECK (hidden_tiles LIKE '[%]'),
    updated_at    TIMESTAMP   NOT NULL DEFAULT NOW(),
    updated_by    VARCHAR(100)
);

COMMENT ON TABLE  dashboard_tile_visibility IS
    'Per-role dashboard tile allowlist — a tile key present in hidden_tiles is hidden for users carrying that role. Missing row = show all.';
COMMENT ON COLUMN dashboard_tile_visibility.hidden_tiles IS
    'JSONB array of tile keys — e.g. ["totalUsers","failedLogins"]. Known keys: totalUsers, openRecords, openCapas, openIncidents, documents, pendingReview, activePrograms, complianceRate, overallCompliance, totalActions, failedLogins, ecDue30d.';
