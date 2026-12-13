-- Phase 3 Block #8 — Role × SOP / Training-Program matrix.
--
-- lms_role_requirement — per-role mandatory list.
-- lms_user_requirement — per-user required list (computed from
--                        the role matrix + any role-overrides).
-- Both carry due_by so the LMS dashboard can flag overdue.

CREATE TABLE IF NOT EXISTS lms_role_requirement (
    id BIGSERIAL PRIMARY KEY,
    role_id      BIGINT NOT NULL REFERENCES roles(id),
    program_id   BIGINT NOT NULL REFERENCES training_programs(id),
    mandatory    BOOLEAN NOT NULL DEFAULT TRUE,
    due_within_days INTEGER,            -- days after role assignment / SOP revision
    notes        TEXT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_role_program UNIQUE (role_id, program_id)
);

CREATE INDEX IF NOT EXISTS idx_lrr_role    ON lms_role_requirement (role_id)    WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_lrr_program ON lms_role_requirement (program_id) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS lms_user_requirement (
    id BIGSERIAL PRIMARY KEY,
    user_id        BIGINT NOT NULL REFERENCES users(id),
    program_id     BIGINT NOT NULL REFERENCES training_programs(id),
    source         VARCHAR(20) NOT NULL DEFAULT 'ROLE'
        CHECK (source IN ('ROLE','MANUAL','SOP_REVISION')),
    source_role_id BIGINT,
    due_by         DATE,
    completed_at   TIMESTAMP,
    status         VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING','IN_PROGRESS','COMPLETED','OVERDUE','WAIVED')),

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_user_program UNIQUE (user_id, program_id)
);

CREATE INDEX IF NOT EXISTS idx_lur_user_status
    ON lms_user_requirement (user_id, status) WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_lur_due
    ON lms_user_requirement (due_by) WHERE is_deleted = FALSE AND status IN ('PENDING','IN_PROGRESS','OVERDUE');
