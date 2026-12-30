-- No foreign key: clinics lives in patient_db. Database-per-service means the default
-- clinic's id is an agreed constant, matching patient-service V7, not a reference.
ALTER TABLE appointments ADD COLUMN clinic_id BIGINT;

UPDATE appointments SET clinic_id = 1 WHERE clinic_id IS NULL;

-- The default keeps today's code working until bookings stamp the clinic from the token;
-- it is dropped in that same step.
ALTER TABLE appointments ALTER COLUMN clinic_id SET NOT NULL;
ALTER TABLE appointments ALTER COLUMN clinic_id SET DEFAULT 1;

CREATE INDEX idx_appointments_clinic_id ON appointments (clinic_id);
