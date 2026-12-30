-- Layer 3 of multi-tenancy: the database refuses cross-clinic rows even when the application
-- forgets to ask for them. Policies are keyed on app.clinic_id, which the application sets with
-- SET LOCAL at the start of every transaction from the JWT's clinic_id claim.
--
-- A superuser bypasses row-level security entirely, FORCE included, so this only works if the
-- application connects as an ordinary role. ${app_db_user} is that role; the owner (which Flyway
-- connects as) keeps its bypass so migrations and data fixes still work.
--
-- Postgres has no CREATE ROLE IF NOT EXISTS, hence the DO block. The password is a single-quoted
-- literal, not dollar-quoted: Flyway does not replace placeholders inside a dollar-quoted string,
-- which silently leaves the role with the literal text as its password. POSTGRES_APP_PASSWORD
-- must therefore contain no single quote.

DO $do$
BEGIN
    IF EXISTS (SELECT 1 FROM pg_roles WHERE rolname = '${app_db_user}') THEN
        ALTER ROLE ${app_db_user}
            WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS INHERIT
            PASSWORD '${app_db_password}';
    ELSE
        CREATE ROLE ${app_db_user}
            WITH LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOBYPASSRLS INHERIT
            PASSWORD '${app_db_password}';
    END IF;
END
$do$;

GRANT USAGE ON SCHEMA public TO ${app_db_user};
GRANT SELECT, INSERT, UPDATE, DELETE ON patients, doctor_profiles, audit_logs, users TO ${app_db_user};

-- Read only: clinics is the tenant registry. Nothing in the API creates or edits a clinic;
-- Stage 6 onboards one with an ops script that connects as the owner.
GRANT SELECT ON clinics TO ${app_db_user};

GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ${app_db_user};

-- So a later migration that adds a table does not have to remember the grant, which would
-- otherwise show up as a permission error on the first request after a deploy.
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_db_user};
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO ${app_db_user};

ALTER TABLE patients        ENABLE ROW LEVEL SECURITY;
ALTER TABLE patients        FORCE  ROW LEVEL SECURITY;
ALTER TABLE audit_logs      ENABLE ROW LEVEL SECURITY;
ALTER TABLE audit_logs      FORCE  ROW LEVEL SECURITY;
ALTER TABLE doctor_profiles ENABLE ROW LEVEL SECURITY;
ALTER TABLE doctor_profiles FORCE  ROW LEVEL SECURITY;
ALTER TABLE users           ENABLE ROW LEVEL SECURITY;
ALTER TABLE users           FORCE  ROW LEVEL SECURITY;

-- NULLIF guards the empty string: ''::bigint raises, which would turn a missing setting into a
-- failed query instead of an empty result.

-- Patient data, the audit trail and doctor profiles fail closed: no app.clinic_id means no rows
-- and no writes. Login resolves a doctor's profile inside that user's own clinic for this reason.
CREATE POLICY patients_clinic_isolation ON patients
    USING      (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint)
    WITH CHECK (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint);

CREATE POLICY audit_logs_clinic_isolation ON audit_logs
    USING      (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint)
    WITH CHECK (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint);

CREATE POLICY doctor_profiles_clinic_isolation ON doctor_profiles
    USING      (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint)
    WITH CHECK (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint);

-- users is deliberately global: email is the login name and is unique across every clinic, and
-- both the login lookup and JwtAuthFilter read a user before a clinic exists. Reads stay open so
-- the duplicate-email check keeps meaning "taken anywhere"; writes are clinic-scoped, so no
-- clinic can create, change or delete another clinic's account.
CREATE POLICY users_global_read ON users FOR SELECT
    USING (true);

CREATE POLICY users_clinic_isolation ON users
    USING      (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint)
    WITH CHECK (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint);
