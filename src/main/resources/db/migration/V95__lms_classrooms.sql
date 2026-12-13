-- Phase 4 Stage 8D (TM-6 / TM-21 / TM-23 / TM-24) — classroom entity.
--
-- A classroom (training room) is a reusable physical space with a
-- fixed capacity and optional equipment list. A TrainingSession may
-- book a classroom; when it does, attendance is capped at the
-- classroom's capacity (TM-21), which closes the 1:1 gating gap
-- (TM-23 / TM-24): the session cannot admit more trainees than the
-- room physically seats.
--
-- The `classroom_id` FK on lms_training_sessions is optional — legacy
-- sessions that use a free-text `venue` remain valid. ON DELETE SET
-- NULL so a classroom can be retired without losing historical
-- attendance records that referenced it.

CREATE TABLE IF NOT EXISTS lms_classrooms (
    id             BIGSERIAL PRIMARY KEY,
    code           VARCHAR(64)  NOT NULL UNIQUE,
    name           VARCHAR(200) NOT NULL,
    location       VARCHAR(300),
    capacity       INTEGER      NOT NULL CHECK (capacity > 0),
    equipment      TEXT,                            -- free-text; "Projector, Whiteboard, Wi-Fi"
    description    TEXT,
    is_active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at     TIMESTAMP,
    created_by     VARCHAR(150)
);

CREATE INDEX IF NOT EXISTS idx_classroom_active ON lms_classrooms (is_active);
CREATE INDEX IF NOT EXISTS idx_classroom_code   ON lms_classrooms (code);

ALTER TABLE lms_training_sessions
    ADD COLUMN IF NOT EXISTS classroom_id BIGINT;

ALTER TABLE lms_training_sessions
    ADD CONSTRAINT fk_session_classroom
    FOREIGN KEY (classroom_id)
    REFERENCES lms_classrooms (id)
    ON DELETE SET NULL;

CREATE INDEX IF NOT EXISTS idx_session_classroom ON lms_training_sessions (classroom_id);

COMMENT ON COLUMN lms_training_sessions.classroom_id IS
    'Phase 4 Stage 8D — booked classroom; attendance is capped at classroom.capacity when set';
