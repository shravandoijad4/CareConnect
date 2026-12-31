-- Layer 3 of multi-tenancy, appointment-service half: the database refuses cross-clinic rows even
-- when the application forgets to ask for them. The policy is keyed on app.clinic_id, which the
-- application sets with SET LOCAL at the start of every transaction from the JWT's clinic_id claim.
--
-- A superuser bypasses row-level security entirely, FORCE included, so this only works if the
-- application connects as an ordinary role. ${app_db_user} is that role; the owner (which Flyway
-- connects as) keeps its bypass so migrations and data fixes still work.
--
-- Postgres has no CREATE ROLE IF NOT EXISTS, hence the DO block. The password is a single-quoted
-- literal, not dollar-quoted: Flyway does not replace placeholders inside a dollar-quoted string,
-- which silently leaves the role with the literal text as its password. APPOINTMENT_DB_APP_PASSWORD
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
GRANT SELECT, INSERT, UPDATE, DELETE ON appointments TO ${app_db_user};
GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA public TO ${app_db_user};

-- So a later migration that adds a table does not have to remember the grant, which would
-- otherwise show up as a permission error on the first request after a deploy.
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO ${app_db_user};
ALTER DEFAULT PRIVILEGES IN SCHEMA public GRANT USAGE, SELECT ON SEQUENCES TO ${app_db_user};

ALTER TABLE appointments ENABLE ROW LEVEL SECURITY;
ALTER TABLE appointments FORCE  ROW LEVEL SECURITY;

-- There is no users table in this service, so nothing reads a row before the clinic is known and
-- there is no exception to make: appointments fails closed. No app.clinic_id means no rows and no
-- writes.
--
-- NULLIF guards the empty string: ''::bigint raises, which would turn a missing setting into a
-- failed query instead of an empty result. The true in current_setting stops a setting that was
-- never set from raising at all.
CREATE POLICY appointments_clinic_isolation ON appointments
    USING      (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint)
    WITH CHECK (clinic_id = NULLIF(current_setting('app.clinic_id', true), '')::bigint);
