-- Job roles (qms_designation), the training each needs, yearly needs, qualified trainers, one-to-one after a failed exam.
CREATE TABLE lms_job_role_training (
    id              BIGSERIAL PRIMARY KEY,
    designation_id  BIGINT       NOT NULL REFERENCES qms_designation(id),
    program_id      BIGINT       NOT NULL REFERENCES lms_programs(id),
    due_within_days INT          NOT NULL DEFAULT 30,
    added_by        VARCHAR(150) NOT NULL,
    added_at        TIMESTAMP    NOT NULL,
    ended_by        VARCHAR(150),
    ended_at        TIMESTAMP
);
CREATE UNIQUE INDEX uq_job_role_training ON lms_job_role_training(designation_id, program_id) WHERE ended_at IS NULL;

CREATE TABLE lms_yearly_need (
    id             BIGSERIAL PRIMARY KEY,
    year           INT          NOT NULL,
    user_id        BIGINT       NOT NULL REFERENCES users(id),
    program_id     BIGINT       REFERENCES lms_programs(id),
    topic          VARCHAR(300) NOT NULL,
    reason         TEXT,
    month          INT          NOT NULL CHECK (month BETWEEN 1 AND 12),
    status         VARCHAR(20)  NOT NULL DEFAULT 'PROPOSED',
    proposed_by_id BIGINT       NOT NULL,
    proposed_by    VARCHAR(150) NOT NULL,
    proposed_at    TIMESTAMP    NOT NULL,
    decided_by     VARCHAR(150),
    decided_at     TIMESTAMP,
    decision_note  TEXT
);
CREATE INDEX idx_yearly_need ON lms_yearly_need(year, user_id);

CREATE TABLE lms_trainer (
    id            BIGSERIAL PRIMARY KEY,
    user_id       BIGINT       REFERENCES users(id),
    name          VARCHAR(150) NOT NULL,
    organisation  VARCHAR(200),
    qualification TEXT         NOT NULL,
    active        BOOLEAN      NOT NULL DEFAULT TRUE,
    changed_by    VARCHAR(150) NOT NULL,
    changed_at    TIMESTAMP    NOT NULL
);
CREATE TABLE lms_trainer_program (
    trainer_id BIGINT NOT NULL REFERENCES lms_trainer(id),
    program_id BIGINT NOT NULL REFERENCES lms_programs(id),
    PRIMARY KEY (trainer_id, program_id)
);
ALTER TABLE lms_training_sessions ADD COLUMN qualified_trainer_id BIGINT REFERENCES lms_trainer(id);

ALTER TABLE lms_enrollments ADD COLUMN coaching_needed BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE lms_enrollments ADD COLUMN coached_at      TIMESTAMP;
ALTER TABLE lms_enrollments ADD COLUMN coached_by      VARCHAR(150);
ALTER TABLE lms_enrollments ADD COLUMN coaching_note   TEXT;
