-- Every booking now stamps clinic_id from the caller's token, so the DEFAULT 1 that V3 added
-- to keep the pre-multi-tenancy code running has done its job. A default on a tenant column
-- turns a forgotten stamp into a silent row in clinic 1; without it, the NOT NULL fires.
ALTER TABLE appointments ALTER COLUMN clinic_id DROP DEFAULT;
