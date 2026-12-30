-- users.email stays globally unique: it is the login name, so one person has one account.
-- doctor_profiles_user_id_key also stays: one profile per login, regardless of clinic.

ALTER TABLE patients DROP CONSTRAINT patients_email_key;
ALTER TABLE patients ADD CONSTRAINT uq_patients_clinic_email UNIQUE (clinic_id, email);

ALTER TABLE doctor_profiles DROP CONSTRAINT doctor_profiles_license_number_key;
ALTER TABLE doctor_profiles ADD CONSTRAINT uq_doctor_profiles_clinic_license UNIQUE (clinic_id, license_number);
