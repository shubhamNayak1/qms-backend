-- Mails about quality dates, the checklist of an audit, the practical check of
-- on-the-job training, and training done elsewhere or before this system.

CREATE TABLE qms_audit_check (
    id               BIGSERIAL PRIMARY KEY,
    audit_id         BIGINT        NOT NULL REFERENCES qms_audit_schedule(id),
    question         VARCHAR(1000) NOT NULL,
    reference        VARCHAR(200),
    answer           VARCHAR(20)   CHECK (answer IN ('YES', 'NO', 'NOT_APPLICABLE')),
    remark           TEXT,
    answered_by_name VARCHAR(150),
    answered_at      TIMESTAMP,
    removed_reason   VARCHAR(500),
    removed_by_name  VARCHAR(150),
    removed_at       TIMESTAMP
);
CREATE INDEX idx_audit_check ON qms_audit_check(audit_id);

ALTER TABLE lms_programs ADD COLUMN practical_tasks TEXT;

CREATE TABLE lms_practical_check (
    id              BIGSERIAL PRIMARY KEY,
    enrollment_id   BIGINT       NOT NULL REFERENCES lms_enrollments(id),
    checked_on      DATE         NOT NULL,
    passed          BOOLEAN      NOT NULL,
    tasks_json      TEXT         NOT NULL,
    remark          TEXT,
    checked_by_id   BIGINT       NOT NULL REFERENCES users(id),
    checked_by_name VARCHAR(150) NOT NULL,
    created_at      TIMESTAMP    NOT NULL
);
CREATE INDEX idx_practical_check ON lms_practical_check(enrollment_id);

CREATE TABLE lms_earlier_training (
    id              BIGSERIAL PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users(id),
    program_id      BIGINT       REFERENCES lms_programs(id),
    title           VARCHAR(255) NOT NULL,
    provider        VARCHAR(200),
    completed_on    DATE         NOT NULL,
    valid_until     DATE,
    score           INTEGER      CHECK (score BETWEEN 0 AND 100),
    note            VARCHAR(900),
    status          VARCHAR(20)  NOT NULL CHECK (status IN ('WAITING', 'ACCEPTED', 'REFUSED')),
    entered_by_name VARCHAR(150) NOT NULL,
    entered_at      TIMESTAMP    NOT NULL,
    decided_by_name VARCHAR(150),
    decided_at      TIMESTAMP,
    decision_note   VARCHAR(500),
    enrollment_id   BIGINT       REFERENCES lms_enrollments(id)
);
CREATE INDEX idx_earlier_training ON lms_earlier_training(user_id);

INSERT INTO email_templates (code, display_name, subject, html_body, plain_body,
                             variables, enabled, created_at, updated_at, is_deleted)
VALUES
  ('QUALITY_DUE',
   'Quality dates and tasks that wait for you',
   '[{{appName}}] {{headline}}',
   '<p>Hi {{userName}},</p><p>{{message}}</p><p style="white-space:pre-line">{{details}}</p><p><a href="{{deepLink}}">Open {{appName}}</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},' || E'\n\n' || '{{message}}' || E'\n\n' || '{{details}}' || E'\n\n' || 'Open: {{deepLink}}' || E'\n\n' || '— {{appName}}',
   'appName,userName,headline,message,details,deepLink',
   TRUE, NOW(), NOW(), FALSE),
  ('TRAINING_CHECK',
   'A training waits for your check',
   '[{{appName}}] {{headline}}',
   '<p>Hi {{userName}},</p><p>{{message}}</p><p style="white-space:pre-line">{{details}}</p><p><a href="{{deepLink}}">Open the training</a></p><p>— {{appName}}</p>',
   'Hi {{userName}},' || E'\n\n' || '{{message}}' || E'\n\n' || '{{details}}' || E'\n\n' || 'Open: {{deepLink}}' || E'\n\n' || '— {{appName}}',
   'appName,userName,headline,message,details,deepLink',
   TRUE, NOW(), NOW(), FALSE)
ON CONFLICT (code) DO NOTHING;

-- A CAPA that ended as "not effective" is finished.
DROP MATERIALIZED VIEW bi_qms_dept_load;
CREATE MATERIALIZED VIEW bi_qms_dept_load AS
    SELECT COALESCE(department_id, 0) AS department_id,
           record_type,
           COUNT(*) FILTER (WHERE status NOT IN (
               'CLOSED','REJECTED','EFFECTIVENESS_VERIFIED','EFFECTIVENESS_FAILED',
               'COMPLETED','TERMINATED'
           )) AS open_count,
           PERCENTILE_CONT(0.95) WITHIN GROUP (ORDER BY days_open) AS p95_days_open,
           AVG(days_open) AS avg_days_open
      FROM bi_qms_records
     GROUP BY department_id, record_type;

-- The CAPA that QA raised because this one was found not effective
ALTER TABLE qms_capa ADD COLUMN follow_up_capa_id BIGINT REFERENCES qms_capa(id);
