-- Track when a patient record was last modified.
-- NULL means the record has never been updated since it was created.
ALTER TABLE patients ADD COLUMN updated_at TIMESTAMP;
