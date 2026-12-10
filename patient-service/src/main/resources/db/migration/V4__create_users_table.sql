-- Staff accounts (doctors and admins) that can log in.
-- Patients are records managed by staff, not users, so they are not in this table.
CREATE TABLE users (
    id            BIGSERIAL PRIMARY KEY,
    email         VARCHAR(255) NOT NULL UNIQUE,   -- the login name; UNIQUE also creates an index for fast lookup
    password_hash VARCHAR(100) NOT NULL,          -- BCrypt hash (60 chars). The plain password is never stored.
    full_name     VARCHAR(200) NOT NULL,
    role          VARCHAR(20)  NOT NULL
                  CHECK (role IN ('ADMIN', 'DOCTOR')),
    enabled       BOOLEAN      NOT NULL DEFAULT TRUE,  -- lets an admin disable an account without deleting it
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);
