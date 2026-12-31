# CareConnect

Patient management system for clinics: a Spring Boot REST API (`patient-service`) with a React frontend, backed by PostgreSQL.

## Layout

- `patient-service/` — Spring Boot 4.2, Java 21, Maven wrapper (`./mvnw`), port 8081
  - `auth/` — login, JWT (`JwtService`, `JwtAuthFilter`), `User`, `Role` (ADMIN, DOCTOR), `AdminSeeder`
  - `doctor/` — doctor profiles (one per DOCTOR user), `/api/doctors`
  - `clinic/` — the `Clinic` entity and its repository; the only HTTP surface tenants have is public registration, in `provisioning/`
  - `controller/`, `service/`, `repository/`, `model/`, `dto/` — patients
  - `audit/` — audit log of patient actions (ADMIN-only to read)
  - `config/` — `SecurityConfig` (who may call what), CORS, password encoder
  - `exception/` — domain exceptions plus `GlobalExceptionHandler` (one `ApiError` JSON shape)
  - `logging/` — request id and user id in every log line
  - `src/main/resources/db/migration/` — Flyway migrations V1..V11 (V11 adds the app role and row-level security)
  - `clinic/` — `Clinic`, `ClinicRepository`, `ClinicContext` (the clinic every transaction on this thread may touch); `config/ClinicScopedTransactionManager` issues `SET LOCAL app.clinic_id` at the start of every transaction so the V11 policies have a value to check
  - `provisioning/` — a clinic signs itself up. `ClinicRegistrationController` serves the one public write in the service, `POST /api/clinics/register`, which creates the `clinics` row (**`enabled = false`**) and that clinic's first ADMIN in one transaction. Nobody can log in until an operator approves the clinic (`scripts/clinics.ps1`). `ClinicProvisioningService` is that one transaction and connects as the database OWNER (`ProvisioningConfig` builds a `DataSource` from the `spring.flyway.*` properties), because the app role may only read `clinics` and the V11 `WITH CHECK` on `users` would reject the insert. `RegistrationRateLimiter` keeps the public endpoint from being used to create clinics in bulk. `ClinicProvisioner` is the same thing without HTTP: an `ApplicationRunner` under the `provision` profile that `scripts/new-clinic.ps1` drives for a clinic that signs up over the phone — same service, same disabled result, same approval
  - `Dockerfile`, `.dockerignore` — two-stage image: JDK+Maven builds, JRE runs the jar as a non-root user
- `appointment-service/` — Spring Boot 4.2, Java 21, Maven wrapper (`./mvnw`), port 8082; appointments between a patient and a doctor
  - its OWN PostgreSQL database (`appointment_db`, container `appointment-db`, host port 5433) — database-per-service, so no foreign keys to patients or doctors
  - `client/` — `PatientClient` and `DoctorClient` (OpenFeign) resolve the real patient and doctor name from patient-service **at booking and update time only**, so a caller cannot invent a name or book for someone who does not exist. `FeignClientConfig` forwards the caller's own bearer token, so patient-service applies its normal rules
  - the resolved names are stored on the appointment row as a snapshot. Reads never call patient-service: a list of 200 appointments is one database query, not 200 HTTP calls, the page still works while patient-service restarts, and a later rename does not rewrite history
  - `patientName`/`doctorName` are NOT accepted in request bodies — they are derived. A missing patient or doctor returns 404 and an unreachable patient-service returns 503, both as the normal `ApiError` shape
  - `src/main/resources/db/migration/` — Flyway migrations V1..V5 (V5 adds the app role and row-level security)
  - `security/ClinicContext` — the clinic every transaction on this thread may touch; `config/ClinicScopedTransactionManager` issues `SET LOCAL app.clinic_id` at the start of every transaction so the V5 policy has a value to check
  - `security/` — `JwtService` (verify only), `JwtAuthFilter` and `CurrentUser`; `config/SecurityConfig` — verifies the SAME JWTs patient-service issues using the shared `JWT_SECRET`, with no users table and no call to patient-service; identity, role, clinic and doctor profile id come from the token's `subject`, `role`, `clinic_id` and `doctorId` claims
  - roles here: any logged-in staff may READ every appointment; a DOCTOR may only MODIFY their own (update, status change, and booking only for themselves — `doctorId` must match their own), a DOCTOR whose token carries no `doctorId` is denied; only ADMIN may delete; `/actuator/health`, `/actuator/info` and CORS preflight are open
  - `Dockerfile`, `.dockerignore` — two-stage Alpine build running as non-root user `spring`; tests run with `./mvnw test` (Testcontainers, needs Docker; Feign clients mocked)
- `frontend/` — React 18 + TypeScript + Vite, port 5173 (`src/api`, `src/auth`, `src/pages`, `src/components`). Calls the API gateway on `http://localhost:8080` (`VITE_API_BASE_URL`) as its single backend entry point.
  - `Dockerfile`, `nginx.conf`, `.dockerignore` — two-stage image: Node builds static files, nginx serves them (no Node at runtime)
- `docker-compose.yml` — full 7-container stack (`patient-db`, `appointment-db`, `eureka-server`, `patient-service`, `appointment-service`, `api-getway`, `frontend`) on a private `careconnect` network with healthchecks and `EUREKA_SERVICE_URL=http://eureka-server:8761/eureka/`
- `scripts/db.ps1` — run psql inside either database container: `-Service patient` (default) or `-Service appointment`, `-c "SQL"` for one query, `-Help` for usage and the psql commands worth knowing
- `scripts/seed.ps1` — fill both databases with dummy data for testing paging and search: `-Patients`/`-Appointments` to size it, `-ClinicSlug` to choose the tenant (default `default`), `-Clean` to remove only the seeded rows, `-Help` for usage. Every run stamps `clinic_id` and tags its emails with a timestamp, so it can be run repeatedly and into different clinics
- `scripts/clinics.ps1` — the approval desk: `-Pending` (the default) lists clinics waiting, `-All` lists every clinic, `-Approve <slug>` lets one in, `-Disable <slug>` shuts it off again at once. psql inside `patient-db` as the owner, so approving needs credentials nothing on the internet has. Deliberately not an endpoint
- `scripts/new-clinic.ps1` — create a clinic by hand instead of through the public endpoint: `-Slug` (lowercase, hyphenated, becomes a hostname later), `-Name`, `-AdminEmail`, optional `-AdminName`, `-Mode docker` (default, a one-off container from the production image) or `-Mode host` (`./mvnw spring-boot:run`), `-Help` for usage. It prompts for the password rather than taking it as a parameter, so it stays out of shell history and out of the process command line. What it creates is disabled like any other registration, so `scripts/clinics.ps1 -Approve` is still the next step
- `api-getway/` — Spring Cloud Gateway, port 8080 (note: the directory name is misspelled). Explicit routes send `/api/auth|clinics|patients|doctors|users|audit-logs/**` to patient-service and `/api/appointments/**` to appointment-service by service id (`lb://`), resolved through Eureka. Handles browser CORS (`APP_CORS_ALLOWED_ORIGINS`) and deduplicates `Access-Control-Allow-Origin` headers from downstream services. Discovery locator stays on as well, so every service is also reachable at `/{service-id}/**`. Serves one aggregated Swagger UI at `/swagger-ui.html` listing both services, and `/actuator/health` for its own health. Includes `Dockerfile` and `.dockerignore`.
- `eureka-server/` — Netflix Eureka service registry, port 8761 (`/actuator/health`, `Dockerfile`, `.dockerignore`). Every other service registers with it (`EUREKA_SERVICE_URL`, defaulting to `http://localhost:8761/eureka/` on the host); the gateway and OpenFeign clients resolve `lb://` names from it.
- `bruno/` — Bruno API collection (plain-text `.bru` files, version controlled): one folder per area, every request goes through the gateway, `Auth/Login` saves the JWT into the `token` variable and every other request inherits it. `npm run api:test` runs the whole collection headlessly with the `bru` CLI and exits non-zero on a failed assertion; see `bruno/README.md`
- `docs/production-notes.md` — plain-English notes on the production-readiness work, and the list of known problems still to fix
- `docs/multi-tenancy-plan.md` — the plan for serving several clinics from one system: the data model, why `clinic_id` lives in the token, the three layers of isolation, and a seven-stage build order (planned, not started)

## Commands

Two ways to run it.

**Everything in Docker** (closest to production):
- `docker compose up --build` - starts both databases, `eureka-server` (`:8761`), `patient-service` (`:8081`), `appointment-service` (`:8082`), `api-getway` (`:8080`) and `frontend` (`:5173`).
- `docker compose down` stops it; `docker compose down -v` also DELETES the database volumes.
- `docker compose logs -f api-getway` follows one service.
- Rebuild after changing `VITE_API_BASE_URL`: `docker compose build frontend` (Vite bakes it in at build time).

**Database in Docker, app on the host** (faster inner loop):
- Databases only: `docker compose up -d patient-db appointment-db`
- Backend: `cd patient-service && ./mvnw spring-boot:run`; compile check: `./mvnw -q -DskipTests compile`; tests: `./mvnw test` (needs Docker for Testcontainers)
- Frontend: `cd frontend && npm install && npm run dev`; type check and build: `npm run build`

Config comes from a root `.env` (copy `.env.example`): `POSTGRES_*`, `JWT_SECRET` (32+ chars, no default, app will not start without it), `ADMIN_EMAIL`/`ADMIN_PASSWORD`, `APP_CORS_ALLOWED_ORIGINS`, `VITE_API_BASE_URL`. Never commit `.env`.
patient-service uses **two** database roles. `POSTGRES_USER`/`POSTGRES_PASSWORD` is the owner: Flyway connects as it and it may bypass row-level security, which is what lets migrations and data fixes touch every clinic. `POSTGRES_APP_USER` (default `careconnect_app`) / `POSTGRES_APP_PASSWORD` is what the running app connects as; migration V11 creates it NOSUPERUSER/NOBYPASSRLS so the clinic policies actually apply. `POSTGRES_APP_PASSWORD` has no default and must contain no single quote.
`SPRING_PROFILES_ACTIVE=prod` loads `application-prod.yml` on top of `application.yml` (INFO logs, no SQL logging, springdoc off); Compose defaults to `prod`, host runs leave it unset for dev defaults.
`SPRING_PROFILES_ACTIVE=provision` is the by-hand onboarding profile (`application-provision.yml`): no HTTP server, nothing registered in Eureka, `AdminSeeder` off, Flyway still runs. `scripts/new-clinic.ps1` sets it; nothing else should.
Clinic registration is rate limited per caller in memory: `app.registration.max-per-caller` (default 5), `app.registration.max-total` (default 60, a backstop because the caller is read from `X-Forwarded-For` and a direct caller could forge it) and `app.registration.window` (default `PT1H`). Counts are per instance and lost on restart.
`SPRINGDOC_ENABLED=true` turns the OpenAPI JSON and Swagger UI back on without leaving the `prod` profile; it defaults to `false`, so a real deployment stays shut.
Leave `POSTGRES_HOST` unset for host runs (defaults to `localhost`); Compose sets it to the `patient-db` service name for the containerised app.
appointment-service uses its own variables so the one shared `.env` stays unambiguous: `APPOINTMENT_POSTGRES_DB`/`_USER`/`_PASSWORD` create the database in the `appointment-db` container, and `APPOINTMENT_DB_HOST`/`APPOINTMENT_DB_PORT`/`APPOINTMENT_DB_NAME`/`APPOINTMENT_DB_USER`/`APPOINTMENT_DB_PASSWORD` are what the service reads (`APPOINTMENT_DB_PASSWORD` has no default, so the app will not start without it). Leave `APPOINTMENT_DB_HOST` unset for host runs; the default port is 5433.
appointment-service uses **two** database roles for the same reason patient-service does. `APPOINTMENT_DB_USER`/`APPOINTMENT_DB_PASSWORD` is the owner: Flyway connects as it and it may bypass row-level security, which is what lets migrations and data fixes touch every clinic. `APPOINTMENT_DB_APP_USER` (default `careconnect_app`) / `APPOINTMENT_DB_APP_PASSWORD` is what the running service connects as; migration V5 creates it NOSUPERUSER/NOBYPASSRLS so the clinic policy actually applies. `APPOINTMENT_DB_APP_PASSWORD` has no default and must contain no single quote.
Run its database only with `docker compose up -d appointment-db`, then `cd appointment-service && ./mvnw spring-boot:run`.

## Conventions and rules

- Schema changes only through new Flyway migrations. Never edit an applied one. `ddl-auto` is `validate`, so every entity must match a table, or the app fails to start.
- Authorization is enforced on the server in `SecurityConfig`. First matching rule wins, so specific rules go before broad ones and `anyRequest()` stays last. Hiding buttons in the frontend is UX only.
- Roles: ADMIN can delete patients, read audit logs, create users and manage doctors. DOCTOR can read and work with patients and read doctor profiles.
- `JwtAuthFilter` loads the user from the database on each request, so disabling an account takes effect immediately. The authentication name is the user's email.
- Tokens carry `role`, plus a `doctorId` claim (the user's `doctor_profiles.id`) for DOCTOR users, so appointment-service can check ownership without a users table or a call to patient-service. ADMINs and doctors with no profile row get no claim. Tokens issued before this existed have no `doctorId`, so those doctors must log in again.
- Tokens also carry a `clinic_id` claim (the user's `clinics.id`), unconditionally: every user belongs to a clinic. Both services fail closed on it — a token with no `clinic_id` leaves the request anonymous, so it is a 401, never a silent fall back to clinic 1. Everyone must log in again after this change. Nothing filters by the clinic yet; see `docs/multi-tenancy-plan.md`.
- Staff accounts are created by an ADMIN (`POST /api/users`, `POST /api/doctors`); the first admin is seeded from env vars only when the users table is empty. A whole new clinic, with its own first ADMIN, comes from `POST /api/clinics/register` (public) or `scripts/new-clinic.ps1` (by hand) — both run the same `ClinicProvisioningService` on the database owner's connection, not the app role's.
- **Registering a clinic buys no access.** It is created with `enabled = false`, and `Clinic.enabled` is the one switch that decides whether a clinic's people may work: `AuthService` refuses the login (answered as bad credentials, so nobody can probe which clinics exist, are suspended, or are still waiting) and `JwtAuthFilter` rejects a token issued earlier, so approving or suspending takes effect at once rather than when the last token expires. Only an operator with the database owner's credentials flips it (`scripts/clinics.ps1 -Approve|-Disable`). appointment-service does NOT check it: it has no users table, so a token issued before a clinic was suspended still books appointments there until it expires.
- Every query against a tenant table (`patients`, `doctor_profiles`, `audit_logs`, `users`) is scoped to the clinic from the token (`CurrentUser.requireClinicId()`), and every insert stamps it from there — never from a request body or header. Another clinic's row is a 404, never a 403. The exception is `users.email`, which stays globally unique, so the duplicate-login check is deliberately not per clinic.
- Never put emails, passwords or license numbers in logs. Audit rows use the authenticated user, never a client-supplied header.
- All errors return the `ApiError` shape via `GlobalExceptionHandler`; add a handler there for each new domain exception.
- Request DTOs are records with Bean Validation annotations; responses never include `passwordHash`.
- No explanatory comments in code. The *why* lives in `CLAUDE.md` and `docs/production-notes.md`, where it is read once instead of maintained in twenty files. Comment only what code cannot say: a non-obvious workaround, a spec or ticket reference, a deliberate deviation.

## Learning and Engineering Mentor Mode

The developer is learning backend engineering and
software architecture while building this project.

Your responsibility is not just to implement features.
You must also help the developer understand the
engineering behind every implementation.

### Before implementing anything

1. Explain the requirement in simple language.
2. Explain the architecture involved.
3. Identify the files that will be created or modified.
4. Explain the responsibility of each file.
5. Explain how data will flow through the system.
6. Explain important design decisions and alternatives.

Do not immediately start coding.

### During implementation

1. Work in small, understandable steps.
2. Explain why each important class exists.
3. Explain the responsibility of interfaces,
   entities, DTOs, services and repositories.
4. Explain important Spring annotations.
5. Explain how different components communicate.
6. Avoid unnecessary abstractions and overengineering.

### After implementation

Provide:

1. A complete execution flow.
2. A file-by-file explanation of changes.
3. An explanation of important methods.
4. Database operations and SQL implications.
5. Authentication and authorization implications.
6. Error handling and edge cases.
7. Tests and how to execute them.
8. Common interview questions related to the feature.

### Change summary rule (applies to EVERY code change)

Whenever you change code, however small, tell the developer in
simple language and point-wise form:

1. **Problem** - what was wrong or missing, in 1-3 bullets.
2. **How it works** - how the fix or feature works now, in simple steps.
3. **What we added/changed** - list EVERY file touched (full path),
   and for each one say what was added, removed or modified and why.
   Never skip a file, including docs and config like this one.

Keep bullets short and plain; no jargon without a one-line explanation.
Give this summary for every change, not only big features.

Every problem statement must come with a concrete example, so the
developer has something to picture. Not "the endpoint is unbounded"
but "with 500,000 patients this one call builds 500,000 objects in
memory and sends a ~200 MB response".

### New technology rule (applies BEFORE adding any new tech)

Before introducing any new library, tool, framework or pattern,
explain it in this order, then write code:

1. **The problem** - what is broken or missing today, 1-3 bullets,
   each with a concrete example.
2. **How this solves it** - the core idea in plain words.
3. **Where it fits in CareConnect** - the actual files and flow it touches.
4. **Alternatives** - one line each, and why we did not pick them.

Keep it concise, and filter for what still matters now that AI writes
the boilerplate: when to reach for it, what it costs, how it fails,
and how to spot AI-generated config that is wrong. Skip feature tours,
option tables and syntax the tooling generates anyway.

### Teaching rules

- Assume the developer knows basic Java but is
  still learning enterprise application architecture.
- Explain technical terminology when first introduced.
- Use practical examples.
- Never claim the developer understands something
  without checking their understanding.
- Ask 2-3 conceptual questions after completing
  a significant feature.
- Never sacrifice code quality or security for simplicity.

### Keep explanations short (overrides length everywhere above)

The developer's time is limited: maximum understanding, minimum reading.

- Prefer 5-8 bullets over paragraphs. Short sentences, plain words.
- Default shape when one is needed: what is it (1-2 sentences) → why we
  need it → how it works (simple flow) → CareConnect example → the one
  thing to remember.
- One concept at a time. Teach a complex topic in parts and stop; let the
  developer ask for the next part.
- A new term gets 1-2 sentences, with its full name if it is an abbreviation.
- Diagrams (Mermaid, arrows, before/after) only where architecture or data
  flow genuinely needs them, never as decoration.
- Do not explain code line by line unless asked.
- Still state architectural decisions out loud - problem, options, choice,
  trade-off - but one line each.
