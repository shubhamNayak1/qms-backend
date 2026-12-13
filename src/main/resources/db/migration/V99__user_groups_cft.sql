-- Phase 4 Stage 8I — Cross-Functional Teams (user groups).
--
-- A user group is a named bag of users used as a secondary routing
-- target for notifications, assignments and workflow owners. Beyond
-- the primary org (department / designation) a QMS workflow often
-- needs an ad-hoc group — "CAPA Review Team", "Site A QA Reviewers",
-- "GxP Deviation Triage" — that cuts across departments. This
-- schema gives that a first-class home.
--
-- Scoped broadly enough that:
--   - A group can be nested later (parentGroupId reserved for a
--     later batch — not needed yet; absent column so no migration
--     surprises on install).
--   - Memberships carry a role-within-group (MEMBER / LEAD) so the
--     routing engine can prefer the lead when a single owner is
--     needed.

CREATE TABLE IF NOT EXISTS qms_user_groups (
    id             BIGSERIAL  PRIMARY KEY,
    code           VARCHAR(64)  NOT NULL UNIQUE,
    name           VARCHAR(200) NOT NULL,
    description    TEXT,
    purpose        VARCHAR(80),               -- e.g. CFT / REVIEW_BOARD / TRAINING / APPROVAL
    is_active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP,
    created_by     VARCHAR(150),
    is_deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_user_group_active ON qms_user_groups (is_active, is_deleted);
CREATE INDEX IF NOT EXISTS idx_user_group_code   ON qms_user_groups (code);

CREATE TABLE IF NOT EXISTS qms_user_group_members (
    id             BIGSERIAL  PRIMARY KEY,
    group_id       BIGINT     NOT NULL REFERENCES qms_user_groups (id) ON DELETE CASCADE,
    user_id        BIGINT     NOT NULL,
    role_in_group  VARCHAR(16) NOT NULL DEFAULT 'MEMBER' CHECK (role_in_group IN ('MEMBER','LEAD')),
    added_at       TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    added_by       VARCHAR(150),
    CONSTRAINT uq_group_member UNIQUE (group_id, user_id)
);

CREATE INDEX IF NOT EXISTS idx_group_member_user  ON qms_user_group_members (user_id);
CREATE INDEX IF NOT EXISTS idx_group_member_group ON qms_user_group_members (group_id);

COMMENT ON TABLE qms_user_groups        IS 'Phase 4 Stage 8I — Cross-Functional Teams / ad-hoc user groups';
COMMENT ON TABLE qms_user_group_members IS 'Phase 4 Stage 8I — membership (user, group, MEMBER/LEAD)';
