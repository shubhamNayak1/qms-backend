-- Who must read a document, and until when. Rules go by document number, so
-- they hold for every new version; a reading is one person and one version.
CREATE TABLE IF NOT EXISTS dms_reading_rules (
    id            BIGSERIAL PRIMARY KEY,
    doc_number    VARCHAR(40)  NOT NULL,
    kind          VARCHAR(12)  NOT NULL,
    target_id     BIGINT,
    target_name   VARCHAR(200) NOT NULL,
    days          INTEGER      NOT NULL,
    added_by_name VARCHAR(150) NOT NULL,
    added_at      TIMESTAMP    NOT NULL,
    ended_by_name VARCHAR(150),
    ended_at      TIMESTAMP,
    end_reason    VARCHAR(1000)
);
CREATE INDEX IF NOT EXISTS idx_dms_reading_rule ON dms_reading_rules (doc_number) WHERE ended_at IS NULL;

CREATE TABLE IF NOT EXISTS dms_readings (
    id          BIGSERIAL PRIMARY KEY,
    document_id BIGINT       NOT NULL REFERENCES dms_documents (id),
    doc_number  VARCHAR(40)  NOT NULL,
    version     VARCHAR(10)  NOT NULL,
    user_id     BIGINT       NOT NULL,
    user_name   VARCHAR(200) NOT NULL,
    department  VARCHAR(150),
    asked_at    TIMESTAMP    NOT NULL,
    due_on      DATE         NOT NULL,
    read_at     TIMESTAMP,
    ended_at    TIMESTAMP,
    end_reason  VARCHAR(200),
    UNIQUE (document_id, user_id)
);
CREATE INDEX IF NOT EXISTS idx_dms_reading_user ON dms_readings (user_id) WHERE read_at IS NULL AND ended_at IS NULL;

-- Rooms, lines and equipment. The QR code on the wall leads to what is current.
CREATE TABLE IF NOT EXISTS dms_places (
    id              BIGSERIAL PRIMARY KEY,
    name            VARCHAR(150) NOT NULL,
    kind            VARCHAR(12)  NOT NULL,
    department      VARCHAR(150),
    code            VARCHAR(40)  NOT NULL UNIQUE,
    active          BOOLEAN      NOT NULL DEFAULT TRUE,
    created_by_name VARCHAR(150) NOT NULL,
    created_at      TIMESTAMP    NOT NULL
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_dms_place_name ON dms_places (LOWER(name));

CREATE TABLE IF NOT EXISTS dms_place_documents (
    id            BIGSERIAL PRIMARY KEY,
    place_id      BIGINT       NOT NULL REFERENCES dms_places (id),
    doc_number    VARCHAR(40)  NOT NULL,
    added_by_name VARCHAR(150) NOT NULL,
    added_at      TIMESTAMP    NOT NULL,
    ended_by_name VARCHAR(150),
    ended_at      TIMESTAMP
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_dms_place_doc ON dms_place_documents (place_id, doc_number) WHERE ended_at IS NULL;
