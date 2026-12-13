-- Phase 4 Stage 4 / Block #5 — Periodic Access Review.
--
-- Compliance requires periodic (quarterly / yearly) attestation that each
-- user's roles + permissions are still appropriate. A cycle produces one
-- review line per (user, role) pair; a reviewer sets the line verdict
-- APPROVED | REVOKE | MODIFY, with a free-text comment.
--
-- Cycle lifecycle:
--   DRAFT     — created by admin, scope defined, no lines yet
--   OPEN      — lines generated, reviewers can attest
--   CLOSED    — all lines attested (or forced closed by admin)
--
-- Line verdict:
--   PENDING   — initial state, no action taken
--   APPROVED  — keep the role assignment as-is
--   REVOKE    — revoke the role on close (follow-up ticket)
--   MODIFY    — change required, see comment

CREATE TABLE IF NOT EXISTS qms_access_review_cycle (
    id             BIGSERIAL PRIMARY KEY,
    code           VARCHAR(40)  NOT NULL,
    title          VARCHAR(200) NOT NULL,
    description    TEXT,

    scope_site_ids TEXT,                 -- JSON array of site ids, NULL = all sites
    scope_role_ids TEXT,                 -- JSON array of role ids,  NULL = all roles

    status         VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT', 'OPEN', 'CLOSED')),
    opened_at      TIMESTAMP,
    closed_at      TIMESTAMP,
    due_date       DATE,

    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    created_by     VARCHAR(100),
    updated_by     VARCHAR(100),
    is_deleted     BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_access_cycle_code UNIQUE (code)
);

CREATE INDEX IF NOT EXISTS idx_access_cycle_status
    ON qms_access_review_cycle (status) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_access_review_line (
    id             BIGSERIAL PRIMARY KEY,
    cycle_id       BIGINT NOT NULL REFERENCES qms_access_review_cycle(id),
    user_id        BIGINT NOT NULL REFERENCES users(id),
    role_id        BIGINT NOT NULL REFERENCES roles(id),

    reviewer_id    BIGINT REFERENCES users(id),
    verdict        VARCHAR(15) NOT NULL DEFAULT 'PENDING'
        CHECK (verdict IN ('PENDING', 'APPROVED', 'REVOKE', 'MODIFY')),
    comment        TEXT,
    reviewed_at    TIMESTAMP,

    created_at     TIMESTAMP,
    updated_at     TIMESTAMP,
    created_by     VARCHAR(100),
    updated_by     VARCHAR(100),
    is_deleted     BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_access_line UNIQUE (cycle_id, user_id, role_id)
);

CREATE INDEX IF NOT EXISTS idx_access_line_cycle_verdict
    ON qms_access_review_line (cycle_id, verdict) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_access_line_reviewer_pending
    ON qms_access_review_line (reviewer_id)
    WHERE is_deleted = FALSE AND verdict = 'PENDING';
