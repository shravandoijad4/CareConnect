-- One doctor has many patients. Nullable: existing patients stay unassigned (ADMIN-only visible).
-- If a doctor profile is deleted, its patients become unassigned instead of being deleted.
ALTER TABLE patients
    ADD COLUMN doctor_id BIGINT REFERENCES doctor_profiles(id) ON DELETE SET NULL;

CREATE INDEX idx_patients_doctor_id ON patients(doctor_id);
