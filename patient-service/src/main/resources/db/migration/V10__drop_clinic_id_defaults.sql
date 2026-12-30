-- Every write now stamps clinic_id from the caller's token, so the DEFAULT 1 that V8 added
-- to keep the pre-multi-tenancy code running has done its job. A default on a tenant column
-- turns a forgotten stamp into a silent row in clinic 1; without it, the NOT NULL fires.
ALTER TABLE users           ALTER COLUMN clinic_id DROP DEFAULT;
ALTER TABLE doctor_profiles ALTER COLUMN clinic_id DROP DEFAULT;
ALTER TABLE patients        ALTER COLUMN clinic_id DROP DEFAULT;
ALTER TABLE audit_logs      ALTER COLUMN clinic_id DROP DEFAULT;
