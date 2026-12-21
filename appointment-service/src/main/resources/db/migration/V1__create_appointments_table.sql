CREATE TABLE appointments (
    id                    BIGSERIAL PRIMARY KEY,
    patient_id            BIGINT       NOT NULL,
    doctor_id             BIGINT       NOT NULL,
    patient_name          VARCHAR(150) NOT NULL,
    doctor_name           VARCHAR(150) NOT NULL,
    appointment_date_time TIMESTAMP    NOT NULL,
    status                VARCHAR(20)  NOT NULL
);

CREATE INDEX idx_appointments_patient_id ON appointments (patient_id);
CREATE INDEX idx_appointments_doctor_id  ON appointments (doctor_id);
