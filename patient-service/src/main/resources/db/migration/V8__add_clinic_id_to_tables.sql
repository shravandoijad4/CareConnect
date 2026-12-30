ALTER TABLE users           ADD COLUMN clinic_id BIGINT REFERENCES clinics(id);
ALTER TABLE doctor_profiles ADD COLUMN clinic_id BIGINT REFERENCES clinics(id);
ALTER TABLE patients        ADD COLUMN clinic_id BIGINT REFERENCES clinics(id);
ALTER TABLE audit_logs      ADD COLUMN clinic_id BIGINT REFERENCES clinics(id);

UPDATE users           SET clinic_id = 1 WHERE clinic_id IS NULL;
UPDATE doctor_profiles SET clinic_id = 1 WHERE clinic_id IS NULL;
UPDATE patients        SET clinic_id = 1 WHERE clinic_id IS NULL;
UPDATE audit_logs      SET clinic_id = 1 WHERE clinic_id IS NULL;

ALTER TABLE users           ALTER COLUMN clinic_id SET NOT NULL;
ALTER TABLE doctor_profiles ALTER COLUMN clinic_id SET NOT NULL;
ALTER TABLE patients        ALTER COLUMN clinic_id SET NOT NULL;
ALTER TABLE audit_logs      ALTER COLUMN clinic_id SET NOT NULL;

-- The default keeps today's code working: nothing sets clinic_id until the service
-- reads it from the token, so an INSERT that never mentions the column still lands
-- in the default clinic. These four defaults are dropped in that same step.
ALTER TABLE users           ALTER COLUMN clinic_id SET DEFAULT 1;
ALTER TABLE doctor_profiles ALTER COLUMN clinic_id SET DEFAULT 1;
ALTER TABLE patients        ALTER COLUMN clinic_id SET DEFAULT 1;
ALTER TABLE audit_logs      ALTER COLUMN clinic_id SET DEFAULT 1;

CREATE INDEX idx_patients_clinic_id   ON patients (clinic_id);
CREATE INDEX idx_audit_logs_clinic_id ON audit_logs (clinic_id);
