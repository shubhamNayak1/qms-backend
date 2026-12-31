-- The investigation of a deviation, incident, complaint or CAPA: team, cause-and-effect diagram, 5-Why, root cause.
CREATE TABLE qms_investigation (
    id             BIGSERIAL PRIMARY KEY,
    record_type    VARCHAR(30)  NOT NULL,
    record_id      BIGINT       NOT NULL,
    lead_id        BIGINT       NOT NULL,
    lead_name      VARCHAR(150) NOT NULL,
    team           TEXT         NOT NULL DEFAULT '[]',   -- [{id, name, role}]
    causes         TEXT         NOT NULL DEFAULT '{}',   -- {MAN: ["..."], MACHINE: [...]}
    whys           TEXT         NOT NULL DEFAULT '[]',   -- ["because ...", ...]
    root_cause     TEXT,
    started_on     DATE         NOT NULL,
    due_on         DATE         NOT NULL,
    completed_at   TIMESTAMP,
    completed_by   VARCHAR(150),
    created_at     TIMESTAMP    NOT NULL,
    updated_at     TIMESTAMP    NOT NULL,
    CONSTRAINT uq_investigation UNIQUE (record_type, record_id)
);

-- Lead and team: they see the record while they work on it, wherever they belong.
CREATE TABLE qms_investigation_member (
    investigation_id BIGINT NOT NULL REFERENCES qms_investigation(id),
    user_id          BIGINT NOT NULL,
    PRIMARY KEY (investigation_id, user_id)
);
