-- Permanent record of who did what to which record, and when.
-- Rows are only ever inserted, never updated or deleted.
-- There is deliberately NO foreign key to patients: the audit trail must
-- survive even after the patient row itself has been deleted.
CREATE TABLE audit_logs (
    id           BIGSERIAL PRIMARY KEY,
    action       VARCHAR(20)  NOT NULL,   -- CREATE, VIEW, UPDATE, DELETE
    entity_type  VARCHAR(50)  NOT NULL,   -- e.g. PATIENT
    entity_id    BIGINT       NOT NULL,
    performed_by VARCHAR(100) NOT NULL,   -- user id (from X-User-Id header until login exists)
    request_id   VARCHAR(64),             -- matches the requestId in the application logs
    ip_address   VARCHAR(45),             -- 45 chars fits IPv6
    details      TEXT,                    -- JSON, e.g. which fields changed (old/new values)
    created_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_audit_logs_entity     ON audit_logs (entity_type, entity_id);
CREATE INDEX idx_audit_logs_created_at ON audit_logs (created_at);
