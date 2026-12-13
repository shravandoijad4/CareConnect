# CareConnect

Patient management system for clinics: a Spring Boot REST API (`patient-service`) with a React frontend, backed by PostgreSQL.

## Layout

- `patient-service/` — Spring Boot 4.2, Java 21, Maven wrapper (`./mvnw`), port 8081
  - `auth/` — login, JWT (`JwtService`, `JwtAuthFilter`), `User`, `Role` (ADMIN, DOCTOR), `AdminSeeder`
  - `doctor/` — doctor profiles (one per DOCTOR user), `/api/doctors`
  - `controller/`, `service/`, `repository/`, `model/`, `dto/` — patients
  - `audit/` — audit log of patient actions (ADMIN-only to read)
  - `config/` — `SecurityConfig` (who may call what), CORS, password encoder
  - `exception/` — domain exceptions plus `GlobalExceptionHandler` (one `ApiError` JSON shape)
  - `logging/` — request id and user id in every log line
  - `src/main/resources/db/migration/` — Flyway migrations V1..V5
- `frontend/` — React 18 + TypeScript + Vite, port 5173 (`src/api`, `src/auth`, `src/pages`, `src/components`)
- `docker-compose.yml` — Postgres only (container `patient-db`)
- `scripts/db.ps1` — run psql inside the Postgres container (`-c "SQL"` for one query)

## Commands

- Database: `docker compose up -d`
- Backend: `cd patient-service && ./mvnw spring-boot:run`; compile check: `./mvnw -q -DskipTests compile`; tests: `./mvnw test`
- Frontend: `cd frontend && npm install && npm run dev`; type check and build: `npm run build`
- Config comes from a root `.env` (copy `.env.example`): `POSTGRES_*`, `JWT_SECRET` (32+ chars, no default, app will not start without it), `ADMIN_EMAIL`/`ADMIN_PASSWORD`. Never commit `.env`.

## Conventions and rules

- Schema changes only through new Flyway migrations. Never edit an applied one. `ddl-auto` is `validate`, so every entity must match a table, or the app fails to start.
- Authorization is enforced on the server in `SecurityConfig`. First matching rule wins, so specific rules go before broad ones and `anyRequest()` stays last. Hiding buttons in the frontend is UX only.
- Roles: ADMIN can delete patients, read audit logs, create users and manage doctors. DOCTOR can read and work with patients and read doctor profiles.
- `JwtAuthFilter` loads the user from the database on each request, so disabling an account takes effect immediately. The authentication name is the user's email.
- Staff accounts are created by an ADMIN (`POST /api/users`, `POST /api/doctors`); the first admin is seeded from env vars only when the users table is empty.
- Never put emails, passwords or license numbers in logs. Audit rows use the authenticated user, never a client-supplied header.
- All errors return the `ApiError` shape via `GlobalExceptionHandler`; add a handler there for each new domain exception.
- Request DTOs are records with Bean Validation annotations; responses never include `passwordHash`.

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
