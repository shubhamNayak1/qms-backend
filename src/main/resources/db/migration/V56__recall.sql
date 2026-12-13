-- Phase 3 Block #5 — product-recall module.
--
-- qms_recall           header: product, class (I/II/III), scope, status
-- qms_recall_batch     one row per batch in scope; carries recovery
--                      counts and disposition.
-- qms_recall_notice    regulator / customer notifications dispatched.

CREATE TABLE IF NOT EXISTS qms_recall (
    id BIGSERIAL PRIMARY KEY,

    recall_number   VARCHAR(30) NOT NULL UNIQUE,
    product_name    VARCHAR(200) NOT NULL,
    recall_class    VARCHAR(10) NOT NULL DEFAULT 'II'
        CHECK (recall_class IN ('I','II','III')),
    reason          TEXT NOT NULL,
    scope           VARCHAR(20) NOT NULL DEFAULT 'DOMESTIC'
        CHECK (scope IN ('DOMESTIC','INTERNATIONAL','GLOBAL')),

    status          VARCHAR(20) NOT NULL DEFAULT 'DRAFT'
        CHECK (status IN ('DRAFT','INITIATED','IN_PROGRESS','COMPLETED','TERMINATED')),

    initiated_at    TIMESTAMP,
    completed_at    TIMESTAMP,
    initiated_by_id BIGINT,
    initiated_by_name VARCHAR(150),

    source_record_type VARCHAR(30),          -- MARKET_COMPLAINT / DEVIATION / OOS
    source_record_id   BIGINT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_recall_status  ON qms_recall (status)        WHERE is_deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_recall_product ON qms_recall (product_name)  WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_recall_batch (
    id BIGSERIAL PRIMARY KEY,
    recall_id       BIGINT NOT NULL REFERENCES qms_recall(id),

    batch_number    VARCHAR(80) NOT NULL,
    manufactured_on DATE,
    expires_on      DATE,
    quantity_shipped  INTEGER,
    quantity_in_market INTEGER,
    quantity_recovered INTEGER,
    disposition     VARCHAR(30)
        CHECK (disposition IS NULL OR disposition IN ('QUARANTINE','DESTRUCTION','REWORK','RETURN_TO_VENDOR')),
    notes           TEXT,

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE,

    CONSTRAINT uq_recall_batch UNIQUE (recall_id, batch_number)
);

CREATE INDEX IF NOT EXISTS idx_recall_batch_recall ON qms_recall_batch (recall_id) WHERE is_deleted = FALSE;

CREATE TABLE IF NOT EXISTS qms_recall_notice (
    id BIGSERIAL PRIMARY KEY,
    recall_id  BIGINT NOT NULL REFERENCES qms_recall(id),

    kind        VARCHAR(30) NOT NULL
        CHECK (kind IN ('REGULATOR','DISTRIBUTOR','CUSTOMER','PUBLIC_NOTICE')),
    sent_to     VARCHAR(255) NOT NULL,
    subject     VARCHAR(255),
    body        TEXT,
    sent_at     TIMESTAMP NOT NULL,
    sent_by_name VARCHAR(150),
    attachment_ref VARCHAR(500),

    created_at    TIMESTAMP,
    updated_at    TIMESTAMP,
    created_by    BIGINT,
    updated_by    BIGINT,
    is_deleted    BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_recall_notice_recall ON qms_recall_notice (recall_id, sent_at DESC) WHERE is_deleted = FALSE;
