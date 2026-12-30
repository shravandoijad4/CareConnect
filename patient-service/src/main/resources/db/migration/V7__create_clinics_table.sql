CREATE TABLE clinics (
    id         BIGSERIAL PRIMARY KEY,
    name       VARCHAR(200) NOT NULL,
    slug       VARCHAR(100) NOT NULL UNIQUE,
    enabled    BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Explicit id: appointment_db is a separate database and cannot read this table,
-- so the default clinic's id has to be an agreed constant, not whatever a sequence hands out.
INSERT INTO clinics (id, name, slug) VALUES (1, 'Default Clinic', 'default');
SELECT setval(pg_get_serial_sequence('clinics', 'id'), (SELECT max(id) FROM clinics), true);
