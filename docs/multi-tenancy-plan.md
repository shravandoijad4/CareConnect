# Multi-tenancy — serving many clinics from one system

**Status:** planned, not started. Written 2026-12-30.

**Goal:** one deployment serving several paying clinics, each seeing only its own
patients, doctors and appointments.

---

## The decision, and what it costs

Two ways to serve many clinics:

| | Separate install per clinic | **One shared system (chosen)** |
|---|---|---|
| Code change | almost none | large |
| Risk of one clinic seeing another's data | impossible | one missed `WHERE` away |
| Cost per clinic | a server each | pennies after the first |
| Onboarding | run a deployment | create a row |
| Good up to | ~20 clinics | thousands |

We chose the shared system because the goal is several paying clinics, not one pilot.
That choice buys cheap growth and pays for it with one specific danger: a single forgotten
filter shows Dr Sharma another clinic's patient records. That is a reportable data breach,
not a bug. Everything below exists to make that unlikely rather than inevitable.

---

## The data model

One new table, `clinics`. Every other table gets a `clinic_id` pointing at it.

```
clinics
   |-- users            (+ clinic_id)
   |-- doctor_profiles  (+ clinic_id)
   |-- patients         (+ clinic_id)
   |-- audit_logs       (+ clinic_id)
   \-- appointments     (+ clinic_id)   <- appointment_db, same column, no FK
```

### Unique constraints change, and this is easy to miss

`patients.email` is unique across the whole table today. With two clinics, Sunrise cannot
register a patient whose email City Hospital already holds — and worse, a clinic can probe
for another clinic's patients by watching which emails get rejected. A unique constraint
is an information leak when the table is shared.

- `patients.email` becomes `UNIQUE (clinic_id, email)`
- `doctor_profiles.license_number` becomes `UNIQUE (clinic_id, license_number)`
- `users.email` stays globally unique: it is the login name, one person one account

---

## Where `clinic_id` comes from

Every request has to answer "patients of which clinic?". The answer must come from
somewhere the user cannot edit.

| Source | Verdict |
|---|---|
| A request header such as `X-Clinic-Id` | No. The user types another number and reads another clinic's data. |
| The request body | No. Same problem. |
| A database lookup per request | Works, but costs a query on every call, and appointment-service has no users table to look in. |
| **The JWT** | Yes. Signed at login, verified on arrival, free to read. |

This is the same reasoning that already puts `doctorId` in the token for appointment-service.

**The rule:** what decides *what you may see* comes from the token. What decides *what you
asked for* comes from the request.

```
clinic_id, role, doctorId    -> token    (who you are)
page, size, search, status   -> request  (what you want)
```

---

## Three layers of defence

The entire risk of this design is one forgotten `WHERE clinic_id = ?`. So nothing relies on
remembering.

1. **The token decides.** `clinic_id` is a signed claim. It cannot be edited without the
   `JWT_SECRET`.
2. **Filtering is automatic.** A Hibernate filter, or a base Specification every query
   composes with, adds the clinic predicate. Developers cannot forget what they never write.
3. **The database refuses.** Postgres Row-Level Security policies reject rows from another
   clinic even when the application asks for them.

Layers 1 and 2 are application code, and application code has bugs. Layer 3 is the database
saying no regardless. In healthcare, "we had a bug" and "we leaked patient records" are the
same sentence to a regulator.

---

## Build plan

The rule for every stage: **the app works when the stage ends.** Nothing is left half
migrated.

### Stage 1 — Database only ✅ done 2026-12-30

Built as four separate migrations rather than one, so each could be reviewed on its own:

- `patient-service V7__create_clinics_table.sql` — the `clinics` table and one default
  clinic, inserted with an explicit id of 1.
- `patient-service V8__add_clinic_id_to_tables.sql` — `clinic_id` on users,
  doctor_profiles, patients and audit_logs, backfilled to the default clinic, then
  `NOT NULL`, plus indexes on the two tables that grow.
- `patient-service V9__scope_unique_constraints_to_clinic.sql` — `patients.email` and
  `doctor_profiles.license_number` become unique per clinic. `users.email` and
  `doctor_profiles.user_id` stay globally unique.
- `appointment-service V3__add_clinic_id_to_appointments.sql` — the same column with no
  foreign key, because `clinics` is in the other database.

**Correction to this plan:** `NOT NULL` alone would break the app immediately, because no
Java code sets `clinic_id` until Stage 3. Each column is therefore `NOT NULL DEFAULT 1`,
so an insert that never mentions the column still lands in the default clinic and today's
code keeps working untouched. **Stage 3 must drop those defaults** once every write stamps
the value from the token — a default on a tenant column is a silent fallback to clinic 1,
which is exactly the wrong failure mode once there are real tenants.

The default clinic's id is the constant 1 rather than whatever the sequence allocates,
because `appointment_db` cannot read the `clinics` table and the two services must agree
on it. `V7` calls `setval` after the explicit insert so the next clinic gets id 2.

**Verified:** patient-service 33 tests pass, appointment-service 37 tests pass, both
against a fresh Postgres applying every migration in order. Not yet verified against the
live databases, which migrate on the next service restart.

**Known gap:** nothing yet proves the *new* unique rule works — the suite proves the old
rule did not break. A test inserting the same patient email into two different clinics
belongs in Stage 3, where the application knows clinics exist.

### Stage 2 — Put the clinic in the token ✅ done 2026-12-30

- patient-service gained a `Clinic` entity and `ClinicRepository` (no controller, no service:
  clinics have no HTTP surface yet) and `User` now maps `clinic_id` as an `EAGER`
  `@ManyToOne`. Eager, not lazy, because the token is signed and the request is authenticated
  outside any open Hibernate session, where a lazy proxy throws.
- `JwtService.generateToken` adds `clinic_id` unconditionally — every user has a clinic, unlike
  `doctorId` — and refuses to issue a token for a user with none.
- Both `JwtAuthFilter`s read the claim. patient-service carries it on the authentication's
  `details`; appointment-service now carries a `TokenDetails(doctorId, clinicId)` record there
  instead of a bare `Long`, and `CurrentUser.clinicId()` reads it.
- **Fail closed:** a token with no `clinic_id` leaves the request anonymous, so it is a 401.
  Reading a missing claim as clinic 1 is the silent default this whole design exists to prevent,
  and a null clinic carried forward would have sat unchecked until Stage 3.
- `AdminSeeder` seeds the first admin into the clinic with slug `default`, and throws if that
  row is missing rather than creating a user with no clinic.
- Nothing filters by the claim yet. Two clinics would still see each other's data.

**Correction to this plan:** `User.clinic` being `optional = false` means Hibernate refuses to
insert a user without one, so `UserService.createUser` and `DoctorService.create` had to start
stamping the clinic from the caller's token straight away — that part of Stage 3 could not wait.
`Patient`, `DoctorProfile` and `AuditLog` are still unmapped and still rely on the column
default.

**Known gap:** `DoctorService.create` writes the new `users` row with the caller's clinic but the
`doctor_profiles` row still takes the column default of 1. Harmless while clinic 1 is the only
clinic; Stage 3 must map and stamp `DoctorProfile.clinic` before a second one exists.

**Verified:** patient-service 37 tests pass, appointment-service 40 tests pass.
**Consequence:** tokens issued before this have no clinic, so everyone must log in again.

### Stage 3 — Enforce it in patient-service ✅ done 2026-12-30

- `Patient`, `DoctorProfile` and `AuditLog` now map `clinic` as a `LAZY` `@ManyToOne`
  (`optional = false`). Lazy, unlike `User.clinic`: nothing ever reads the clinic back off one
  of these rows, and the filter predicate `clinic.id = ?` resolves to the `clinic_id` column
  without a join, so an eager join would fetch a one-row table twenty times per page for
  nobody. `User.clinic` stays eager because token signing happens outside any session.
- Every repository method that touches a tenant table takes the clinic id, which comes from the
  token via `CurrentUser.requireClinicId()`. There is no unscoped finder left to call by
  accident: `findById`, `findByEmail`, `statsForAdmin`, `claim` and the rest were all replaced
  by clinic-scoped versions rather than supplemented with them.
- The patient list composes `PatientSpecifications.inClinic(...)` first, so the row query and
  the count query Spring Data derives from the same `Specification` can never disagree. An
  unscoped count leaks how many patients the other clinic has.
- The `claim` bulk `UPDATE` carries `p.clinic.id = :clinicId` in its `WHERE` clause. It is the
  one statement that writes without reading first, so a missing predicate there would reassign
  another clinic's patient silently.
- Cross-clinic access is always 404, never 403 — "that record exists but is not yours" is
  itself a fact about another clinic's data.
- `existsByEmail` on patients is now per clinic, matching the `UNIQUE (clinic_id, email)` V9
  created. Telling clinic two that an email is taken when it is only taken in clinic one is
  exactly the probe V9 was written to close. `users.email` stays globally unique, so the user
  duplicate check deliberately stays global.
- Writes stamp the clinic from the token: patients, doctor profiles, users and audit rows.
  The Stage 2 split-brain gap is closed — `DoctorService.create` now stamps both the `users`
  row and the `doctor_profiles` row.
- `V10__drop_clinic_id_defaults.sql` removes the `DEFAULT 1` from all four tables. The columns
  stay `NOT NULL`, so a forgotten stamp is now an immediate insert failure instead of a silent
  row in clinic 1.
- `Patient.email` and `DoctorProfile.licenseNumber` dropped their stale `unique = true`
  attributes for class-level `@Table(uniqueConstraints = ...)` naming the real V9 constraints.
  `validate` never checked them, so the annotations had quietly been lying since V9.

**Verified:** patient-service 53 tests pass, appointment-service 40 tests pass.
`ClinicIsolationIntegrationTest` is the two-clinic test this stage exists for: deleting the
clinic predicate from the patient `Specification` makes three of its fifteen tests fail.

**Known gap:** the scoping is still remembered rather than enforced. `JpaRepository` keeps
handing out `findById` and `findAll`, and nothing stops the next query from skipping the
clinic. Stage 5's row-level security is the layer that makes that impossible rather than
merely incorrect.

### Stage 4 — Enforce it in appointment-service ✅ done 2026-12-30

- `Appointment` maps `clinic_id` as a plain `Long`, not a `@ManyToOne`. There is no `Clinic`
  entity in this service and there must not be one: `clinics` lives in `patient_db`, so the
  column is an agreed id across a service boundary, exactly like `patientId` and `doctorId`.
- Every read is scoped. The paged list composes `AppointmentSpecifications.inClinic(...)` first,
  which covers the row query and the count query Spring derives from the same `Specification`.
  `stats()` takes the clinic in its JPQL `where`: an unscoped count publishes how many
  appointments the other clinic has even when no rows come back. Get by id, update, status
  change and delete all go through `findByIdAndClinicId`. The unscoped `stats()` was replaced,
  not supplemented, and no unscoped finder was declared.
- The clinic check runs **before** the doctor-ownership check. If it ran second, a cross-clinic
  status change would answer 403, and a 403 confirms the appointment exists. Cross-clinic is
  always 404; the 403 is reserved for "your clinic, another doctor's appointment".
- `createAppointment` stamps the clinic from `CurrentUser.requireClinicId()`.
  `CreateAppointmentRequest` has no clinic field, so a body that invents one is ignored.
- A cross-clinic booking fails twice over: patient-service 404s another clinic's patient (Stage 3)
  and the Feign client forwards the caller's own token, so the name lookup never succeeds; and
  even if it did, the row would be stamped with the caller's clinic, not the patient's.
- `V4__drop_clinic_id_default.sql` removes the `DEFAULT 1` from `appointments.clinic_id`. The
  column stays `NOT NULL`, so a forgotten stamp is now an insert failure instead of a silent row
  in clinic 1. A guard test queries `information_schema.columns` so a later migration cannot
  quietly put the default back.

**Verified:** appointment-service 59 tests pass (up from 40), patient-service 53 still pass.
`ClinicIsolationIntegrationTest` is the two-clinic test this stage exists for: deleting the
`inClinic` line from the list path makes eight of its eighteen tests fail.

### Stage 5a — Row-Level Security in patient-service ✅ done 2026-12-30

**The finding that shapes this stage:** the app connected as `careconnect`, a **superuser**. A
superuser bypasses row-level security entirely — `FORCE ROW LEVEL SECURITY` does not reach it
either. Enabling policies and leaving that connection in place would have produced a green test
suite, a "security layer" in the diagram, and zero actual protection. So Stage 5a is as much
about the connection as about the policies.

**Two database roles**

| Role | Used by | Why |
|---|---|---|
| `careconnect` (owner, superuser) | Flyway migrations, ops scripts | bypassing RLS is what lets a migration or a data fix touch every clinic |
| `careconnect_app` (NOSUPERUSER, NOBYPASSRLS) | the running application | the policies actually apply to it |

`V11__row_level_security.sql` creates the second role (idempotently, in a `DO` block, since
Postgres has no `CREATE ROLE IF NOT EXISTS`), grants it DML on the four tenant tables, `SELECT`
on `clinics` and `USAGE, SELECT` on the sequences, then enables and **forces** RLS on
`patients`, `doctor_profiles`, `audit_logs` and `users`.

`FORCE` is there for environments where the table owner is not a superuser — without it the
owner would quietly see everything.

**What each table does when `app.clinic_id` is absent**

| Table | Read | Write |
|---|---|---|
| `patients` | **no rows** | rejected |
| `audit_logs` | **no rows** | rejected |
| `doctor_profiles` | **no rows** | rejected |
| `users` | every row | rejected |
| `clinics` | every row (no RLS) | app role has no write grant |

`users` is the one deliberate exception, and it is not a hole that application code can widen.
Two paths read a user before any clinic can possibly be known: `AuthService.login` looks the
account up by email, and `JwtAuthFilter` loads it again on every request *before* it puts the
clinic on the authentication. `users.email` is globally unique on purpose — one person, one
account — so "is this email taken?" is a global question by design, and scoping it per clinic
would turn a cross-clinic duplicate into a constraint violation instead of a clean 409. Writes
to `users` are still clinic-scoped, so no clinic can create, change or delete another's staff
account.

`doctor_profiles` was the near miss. Login also resolved a doctor's profile id for the
`doctorId` claim with an unscoped `findByUserId`, which would have forced the same exception
onto a genuine tenant table. Instead `AuthService` now resolves the profile **inside that user's
own clinic**, in its own unit of work, and the unscoped finder was deleted. The reason login
is no longer one `@Transactional` block is exactly this: finding the user is global, everything
after it is not.

An authenticated request can never hit the "absent" column, because every transaction it opens
starts after the clinic is on the authentication.

**Setting the variable:** `ClinicScopedTransactionManager` extends `JpaTransactionManager` and
issues `SET LOCAL app.clinic_id = '<id>'` in `doBegin`, from `ClinicContext.currentClinicId()`
(the token's claim, or an explicit `runInClinic` for startup work such as `AdminSeeder`).

- `SET LOCAL`, never `SET`: HikariCP hands the same physical connection to the next request, and
  a non-local setting would carry one clinic into another request — the exact bug this stage exists
  to prevent.
- The transaction manager, not an AOP aspect: an aspect has to be ordered against the transaction
  interceptor to land *inside* the transaction, and Spring Data repositories add their own
  interceptor to the proxy, so the ordering is not reliable. `doBegin` runs for every transaction
  whoever started it — `@Transactional`, a `TransactionTemplate`, or a repository's own default —
  including read-only ones, and nested/`REQUIRES_NEW` transactions set it again.

**Flyway placeholder trap, found the hard way:** the role's password reaches the migration as
`spring.flyway.placeholders.app_db_password`. Flyway does **not** substitute placeholders inside
a dollar-quoted string, so `PASSWORD $pw$${app_db_password}$pw$` silently created the role with
the literal text as its password and every connection failed with "password authentication
failed". The migration uses a single-quoted literal instead, so the password must not contain a
single quote.

**Password in a migration — the trade-off.** It puts a credential in the application's startup
path and in the Flyway history's `script` only by name, not by value — but it does mean the
password is handed to the database by the app that is about to use it, and that anyone who can
run the migration can set it. It belongs in infrastructure provisioning (Terraform, a managed
database's user API, a secrets manager) for a real deployment; it is in the migration here so
that `docker compose up` and `./mvnw test` create a working two-role setup with no manual step.
The migration reads it from an environment variable and never hard-codes it, so moving the role
creation out later is a delete, not a rewrite.

**New environment variables:** `POSTGRES_APP_USER` (default `careconnect_app`) and
`POSTGRES_APP_PASSWORD` (no default — the app refuses to start without it, like `JWT_SECRET`).

**Verified:** patient-service 62 tests pass (53 before, plus 9 in
`RowLevelSecurityIntegrationTest`), appointment-service 59 unchanged. The tests connect as
`careconnect_app`, never the container owner — `@ServiceConnection` had to go, because it hands
Spring the container's superuser credentials.

**The proof that it is real**, with `PatientSpecifications.inClinic` reduced to
`Specification.unrestricted()`:

- app role: `ClinicIsolationIntegrationTest` 15/15 **pass** — the database filtered.
- owner (superuser): the same 3 of 15 fail that failed in Stage 3 — nothing filtered.

**Known gaps:** `clinics` is readable by every clinic (names and slugs, no patient data). The
`ALTER DEFAULT PRIVILEGES` in V11 grants the app role DML on *future* tables automatically, which
is convenient and slightly broad. And appointment-service has no RLS yet — that is Stage 5b.

### Stage 5b — Row-Level Security in appointment-service ✅ done 2026-12-31

The same finding, checked again rather than assumed: `select usesuper, usebypassrls from pg_user
where usename = current_user` against the live `appointment_db` answered `t, t`. The service
connected as `careconnect`, a **superuser with BYPASSRLS**, so policies alone would have been
decoration here too.

**Two database roles**, exactly as in 5a:

| Role | Used by | Why |
|---|---|---|
| `careconnect` (owner, superuser) | Flyway migrations, ops scripts | bypassing RLS is what lets a migration or a data fix touch every clinic |
| `careconnect_app` (NOSUPERUSER, NOBYPASSRLS) | the running service | the policy actually applies to it |

`V5__row_level_security.sql` creates the second role (idempotently, in a `DO` block, with the
password as a single-quoted literal for the Flyway placeholder reason 5a found), grants it DML on
`appointments` and `USAGE, SELECT` on the sequences, sets `ALTER DEFAULT PRIVILEGES` so a later
migration's table needs no remembered grant, then enables and **forces** RLS on `appointments`
with one `appointments_clinic_isolation` policy carrying both `USING` and `WITH CHECK`.

**This stage is simpler than 5a, and that is the point.** There is no `users` table here, so
nothing reads a row before the clinic is known and there is no exception to carve out.
`appointments` fails closed: no `app.clinic_id` means no rows and no writes, full stop.

**The `SET LOCAL` mechanism** is a straight port: `security/ClinicContext` (next to `CurrentUser`
and `TokenDetails`, since it is the caller's tenant identity and this service has no `clinic`
package) and `config/ClinicScopedTransactionManager` + `config/RowLevelSecurityConfig`. `SET LOCAL`,
never `SET`, for the same pooled-connection reason.

**New environment variables:** `APPOINTMENT_DB_APP_USER` (default `careconnect_app`) and
`APPOINTMENT_DB_APP_PASSWORD` (no default — the service refuses to start without it).

**Verified:** appointment-service 67 tests pass (59 before, plus 8 in
`RowLevelSecurityIntegrationTest`), patient-service 62 unchanged. The tests connect as
`careconnect_app`: `@ServiceConnection` had to go from `TestcontainersConfiguration`, because it
hands Spring the container's superuser credentials.

**The proof that it is real**, with the `AppointmentSpecifications.inClinic(...)` line deleted from
`AppointmentService.getAll`: `ClinicIsolationIntegrationTest` 18/18 **pass** — the database
filtered. The same deletion failed 8 of those 18 in Stage 4.

**Known gaps:** the `ALTER DEFAULT PRIVILEGES` is convenient and slightly broad, the same trade-off
5a took. The role's password still reaches the database through a migration rather than through
infrastructure provisioning, also as in 5a.

### Stage 6 — Onboarding a clinic ✅ done 2026-12-31

**Shape:** `POST /api/clinics/register`, public and unauthenticated. It creates the `clinics` row
and that clinic's first ADMIN in one transaction - and the clinic is **`enabled = false`**, so the
admin exists, their password is valid, and login is refused. An operator approves the clinic
separately (`scripts/clinics.ps1 -Approve <slug>`), and only then does anything work.

The first design was ops-only: a `provision` profile and `scripts/new-clinic.ps1`, with no endpoint
at all, because an endpoint whose job is to create tenants is worth attacking. The endpoint is back
because what it creates is inert. A stranger can fill a table with rows nobody can log into; they
cannot obtain access, because access is the operator's decision, taken out of band. The ops path
was kept, for the clinic that signs up over the phone and for a deployment whose web entry point is
not reachable, and it now calls the same `ClinicProvisioningService` - one transaction, one set of
rules, one disabled result, one approval. Nothing about the by-hand path is privileged.

**The connection is the whole problem again, exactly as in Stage 5a.** V11 grants the application
role `SELECT` on `clinics` and nothing more, and the forced `WITH CHECK` on `users` rejects an
insert into a clinic the session is not already in. Registration therefore connects as the
**owner**, and it gets those credentials from `spring.flyway.url/user/password` - the properties
Flyway already resolves - rather than from new environment variables. One place configures the
owner, and no deployment can set one half of it without the other.

The work is plain JDBC on that connection, not the repositories: the `EntityManagerFactory` is
bound to the application role's `DataSource`, so a repository could not reach the owner's session
even if it wanted to. One connection, `autoCommit` off, clinic, admin and audit row, commit - so a
duplicate slug or a duplicate email fails having written nothing. The `DataSource` is a
`DriverManagerDataSource`, not a pool: a registration is rare, and a pool of idle owner connections
would keep the privilege the two-role split exists to remove from the request path.

**`ClinicContext` is not used, and could not be.** It feeds `ClinicScopedTransactionManager`, which
is a JPA transaction manager; this runs no JPA transaction. More fundamentally there is a
chicken-and-egg: the clinic id does not exist until the first insert of the same transaction. What
the code does instead is issue `select set_config('app.clinic_id', <new id>, true)` *between* the
inserts - belt and braces, since the owner bypasses RLS anyway, but it keeps the `users` and
`audit_logs` `WITH CHECK` satisfiable in a deployment whose owner is not a superuser.

**`Clinic.enabled` is now the only thing standing between a stranger and the data.** It had been
dead since Stage 1 - the business lever for "this clinic stopped paying", checked nowhere. Now
`AuthService.login` refuses (as `InvalidCredentialsException`, the same answer as a wrong password:
whether a clinic is suspended, or merely unapproved, is not something a stranger should be able to
probe) and `JwtAuthFilter` filters on it next to `User::isEnabled`, so an **already-issued token
stops working at once** instead of lasting up to an hour. `User.clinic` is `EAGER`, so that check
costs no extra query.

**Known hole in that:** appointment-service does not check it. It has no users table and no call to
patient-service, so a token issued while a clinic was enabled keeps working there until it expires.
Closing it means either an `enabled` flag mirrored across the service boundary or a shorter token
life; neither is in this stage.

**What a stranger learns.** The response is `202 Accepted` with `{"status":"PENDING_APPROVAL",
"message": ...}` and nothing else - no clinic id, no user id, no token. A duplicate email answers
`409`, which does tell an attacker that the address is registered *somewhere*. That is accepted:
`users.email` is globally unique on purpose (one person, one login), so the alternative is
pretending to succeed and leaving a real customer with an account that silently does not exist.
Login remains constant-time and uniform, so the oracle is only here, and the rate limit bounds how
fast it can be used.

**Rate limiting, without a dependency.** `RegistrationRateLimiter` is an in-memory sliding window:
5 per caller per hour by default, plus 60 per hour across all callers. The caller is the first
`X-Forwarded-For` entry (every request arrives from the gateway, so the socket address is the
gateway's for everyone) falling back to the socket address - a header, therefore forgeable by
anyone who can reach the service directly, which is exactly what the second window is for. The
limits are properties: `app.registration.max-per-caller`, `max-total`, `window`. It is deliberately
not a library: counts are lost on restart and are per instance, not shared across a cluster, and
that is enough to turn "ten thousand clinics overnight" into "a handful an hour", which is all an
approval queue needs. A real deployment with several instances wants the limit at the gateway or in
Redis. A body that fails Bean Validation never reaches the limiter, so malformed spam is unlimited -
it writes nothing, so what it costs is CPU.

**Audited.** Registration writes one `audit_logs` row in the new clinic: `CREATE`/`CLINIC`, the new
clinic's id, `performed_by` = the registering admin's email, plus the request id and client IP the
request already carries, and details naming the slug and whether it came from `SELF_REGISTRATION`
or `OPS_SCRIPT`. `performed_by` is normally the authenticated user and here there is none, so it
names the only person involved - the account that was just created. The alternative, leaving it
unaudited, means the single most security-relevant write in the system is the one with no trail;
and a clinic's own audit history then starts with how it came to exist.

**Slug rules:** lowercase letters, digits and single inner hyphens, 3 to 63 characters (a DNS
label), not one of ~45 reserved names (`www`, `api`, `admin`, `app`, `default`, `actuator`,
`patients`, ...). It becomes `sunrise.yourproduct.com` later, so it has to be a valid hostname label
that is not also one of ours. The `@Pattern` on the request record and the check in the service
share one constant, so the endpoint and the ops path cannot drift apart.

**`SecurityConfig`:** `POST /api/clinics/register` is `permitAll`, before `anyRequest()`. The rule
is method-specific and path-exact, so `GET /api/clinics/register`, `GET /api/clinics` and
`POST /api/clinics` all still fall through to `authenticated()` - tested. The gateway gained
`/api/clinics/**` on its patient-service route, so the endpoint is reachable at :8080 like the rest.

**Approving and suspending, the operator's side:**

```
./scripts/clinics.ps1                     # what is waiting
./scripts/clinics.ps1 -All                # every clinic
./scripts/clinics.ps1 -Approve sunrise    # let them in
./scripts/clinics.ps1 -Disable sunrise    # shut them off, effective immediately
```

psql inside `patient-db` as the owner, in the house style of `db.ps1` and `seed.ps1`. Not an
endpoint: approval is the moment a stranger becomes a tenant, so it needs credentials nothing on
the internet has.

**Creating one by hand** (same service, same disabled result, then the same approval):

```
./scripts/new-clinic.ps1 -Slug sunrise -Name "Sunrise Clinic" -AdminEmail admin@sunrise.example
./scripts/new-clinic.ps1 ... -Mode host
./scripts/clinics.ps1 -Approve sunrise
```

`application-provision.yml` still sets `spring.main.web-application-type: none` and
`eureka.client.enabled: false`, so a by-hand run can never be routed a real request; `SecurityConfig`
is `@ConditionalOnWebApplication(type = SERVLET)` to make that possible, and the condition is on the
web type rather than a profile name so that no profile anyone invents can switch the HTTP rules off
while HTTP is still being served. `AdminSeeder` is `@Profile("!provision")`. Flyway still runs, so a
by-hand run cannot land on a schema older than the jar. The password is never a script parameter:
`new-clinic.ps1` prompts twice with `-AsSecureString` and passes it as the environment variable
`APP_PROVISION_ADMIN_PASSWORD`, which stays out of shell history and out of the command line that
Task Manager and `ps` show.

**Verified:** patient-service 83 tests pass (62 before this stage), appointment-service 67 unchanged.
`ClinicRegistrationIntegrationTest` is the stage's own suite: registration creates exactly one
disabled clinic with one ADMIN in it (read back with SQL as the owner), that admin cannot log in,
after approval they can and the token carries the new `clinic_id`, their patient list is empty and
the default clinic's patient is a 404, duplicate slug and duplicate email - in the same clinic and
in another one - are refused with the row counts unchanged, bad and reserved slugs are refused, the
password is a BCrypt hash, the 6th registration from one caller is a 429 in the `ApiError` shape,
and nothing else under `/api/clinics` is public.

**Known gaps:** the rate limit is per instance and lost on restart. Nothing emails the operator that
a clinic is waiting - they have to run the script. Nothing deletes a clinic (see the open question
on offboarding). `clinics` is still readable by every clinic, as Stage 5a noted. And
appointment-service still honours tokens from a suspended clinic until they expire.

### Stage 7 — Isolation test suite

- Bruno requests that log in as two clinics and prove neither sees the other, across list,
  get by id, search, stats and appointments.

**Done when:** the suite fails if any single filter is removed.

---

## What this does not change

The frontend barely moves. The clinic comes from the token, so no page sends it. The only
visible change is showing the clinic name in the header.

---

## Open questions

- **Who may create clinics?** Anyone - `POST /api/clinics/register` is public, because what it
  creates is disabled and therefore worthless until approved. Who may *approve* one is the real
  question, and the answer is ops-only, through `scripts/clinics.ps1`, which needs the database
  owner's credentials. A platform-level role above ADMIN is the next step if approval ever has
  to happen without a shell.
- **What happens when a clinic leaves?** Data export and deletion are a legal obligation,
  not a feature. Not yet designed.
- **Per-clinic settings** (branding, working hours, appointment length) are not in this
  plan. They belong on the `clinics` table when the need is real.
