-- Professional details for staff whose role is DOCTOR. One profile per doctor account.
CREATE TABLE doctor_profiles (
    id                BIGSERIAL PRIMARY KEY,
    user_id           BIGINT       NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    specialization    VARCHAR(100) NOT NULL,
    license_number    VARCHAR(50)  NOT NULL UNIQUE,
    phone             VARCHAR(30),
    department        VARCHAR(100),
    years_experience  INTEGER      CHECK (years_experience BETWEEN 0 AND 80),
    bio               VARCHAR(1000),
    created_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- Doctors created before this migration get a placeholder profile an admin can edit.
INSERT INTO doctor_profiles (user_id, specialization, license_number)
SELECT id, 'General Practice', 'UNSET-' || id FROM users WHERE role = 'DOCTOR';
