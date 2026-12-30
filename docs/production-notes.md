# Production notes

Short notes on making CareConnect production ready.
Only the ideas worth remembering. The details live as comments in the files themselves.

---

## What "production ready" means

**It keeps working when nobody is watching.**

That's the whole idea. A dev app only has to work once, with you sitting there to restart it.
A production app has to survive things you don't control.

The 7 stages each answer one question:

| Stage | Question it answers |
|---|---|
| 1. Docker ✅ | Can someone else run it, exactly? |
| 2. Config ✅ | Can one build run in dev and in production? |
| 3. Tests + CI | What stops broken code getting in? |
| 4. API limits | What happens at 50,000 patients? |
| 5. Observability | It's 2am and it's broken — what do I look at? |
| 6. Auth | Someone is attacking the login — now what? |
| 7. Deploy + backup | The disk dies. Then what? |

---

## Stage 1 — Docker ✅

### The idea

An **image** is a frozen recipe: a filesystem plus a command to run.
A **container** is that recipe actually running.

You build the image once. It runs the same everywhere — your laptop, a teammate's, the cloud.
That's it. Everything else is detail.

### Five things worth remembering

**1. Build tools don't belong in the shipped app.**
We build in one stage (with Java compiler + Maven), then copy *only the finished `.jar`* into a
second, bare stage. The shipped image has no compiler and no source code.
Smaller to deploy, and much less for an attacker to use.

**2. Order your Dockerfile: things that rarely change go first.**
Docker caches each step, and reuses a step only while its inputs are unchanged.
Once one step changes, everything below it rebuilds.

So: copy `pom.xml` → download dependencies → *then* copy `src/`.
Edit a Java file and the dependency download is reused. Rebuild takes seconds, not minutes.
Get it backwards and every build re-downloads everything. It still *works* — it's just slow.

**3. Inside a container, `localhost` means that container.**
Not your machine. Not the database.
Containers find each other by **service name** (`patient-db`), not `localhost`.

This is why connection addresses must be settings, never hardcoded.
Our `application.yml` now uses `${POSTGRES_HOST:localhost}` — defaults to localhost when you
run it directly, and Compose sets it to `patient-db` for the container.

**4. "Started" is not "ready".**
Postgres takes a few seconds *after* its process starts before it accepts connections.
If the app connects in that gap, it crashes — and only *sometimes*, which is the worst kind of bug.

So the database has a **healthcheck**, and the app waits for it to actually pass.
Rule: never assume a dependency is ready just because its container started.

**5. Frontend settings are frozen at build time.**
React/Vite replaces `VITE_API_BASE_URL` with the actual text while building.
After that it's just a string sitting in a JS file.

**You cannot change it later with an environment variable.** You must rebuild the image.
This surprises nearly everyone on their first cloud deploy.

### Two smaller ones

- **Don't run as root.** Containers run as root unless told otherwise. One extra line creates a
  normal user, so a break-in doesn't start with full privileges.
- **`.dockerignore` is a safety file, not just a speed file.** Anything you don't exclude *can* be
  copied into the image by accident. `.env` must never be in there.

### A trap we hit

nginx has an odd rule: headers set in an outer block are inherited by an inner block
**only if the inner block sets no headers of its own.**

Our security headers vanished because each `location` block set a caching header, which silently
cancelled the inherited ones. No error, no warning — just missing headers.

Lesson: **after configuring something, check the actual output.** We only found this by looking at
the real response headers, not by reading the config.

### Commands

```bash
docker compose up --build     # start everything
docker compose down           # stop (data is kept)
docker compose down -v        # stop AND delete the database
docker compose logs -f patient-service
docker compose up -d patient-db   # database only, if running the app directly
```

---

## Stage 2 — Config and profiles ✅

### The idea

**One build, many environments.** The jar you test is the jar you ship. What changes between
your laptop and production is *settings*, never the code.

Spring's tool for that is a **profile**: a named set of extra settings. Start the app with
`SPRING_PROFILES_ACTIVE=prod` and Spring reads `application.yml` first, then merges
`application-prod.yml` **on top**. Only the differences go in the profile file — four keys here.
Nothing is rebuilt, nothing is commented out, and dev stays chatty while production stays quiet.

### Three things worth remembering

**1. Logs must not contain personal data.**
`JwtAuthFilter` used to write the user's email into every log line, so a line looked like
`INFO [a1b2…] [admin@gmail.com] GET /api/patients`. Log files get copied into cloud log viewers,
support tickets and screenshots — all places that email should never reach.

It now writes the user's **database id**: `INFO [a1b2…] [7] GET /api/patients`. The id is
meaningless to anyone without database access, and joins straight back to the `users` table when
you genuinely need the name.

The audit trail is the opposite case — it *exists* to say who did what — so `AuditService` turns
that id back into an email with one lookup by primary key before writing the row. Same audit
screen as before, no email in the logs.

**2. DEBUG logging is not free.**
`org.hibernate.SQL: DEBUG` prints every statement the app runs. At 50 requests a second that is
tens of thousands of lines a minute: disks fill, the log viewer bills by the gigabyte, and the
one WARN you needed is buried. Query parameters can be patient data too. Production runs at
`INFO` / `WARN`; your machine keeps `DEBUG`, which is where it is actually useful.

**3. Don't publish a map of your API.**
Swagger UI lists every endpoint, every field name and every example. That is a gift to someone
probing the service, and it is *not* something a clinic's users need.

**Decision: in production springdoc is switched OFF, not locked behind ADMIN.**
Disabled means the code that builds the OpenAPI document never runs and the paths return 404 —
there is nothing to misconfigure. Putting it behind `hasRole("ADMIN")` would keep it reachable for
internal use, but it stays one bad security rule away from being public. We can revisit this if
the team wants live docs in production; it is a one-line change in `application-prod.yml` plus a
rule in `SecurityConfig`. The permit-all rule for the Swagger paths is deliberately left in place
for dev, with a comment saying prod disables springdoc.

### A trap worth knowing

Disabling springdoc does **not** remove the `permitAll()` rule in `SecurityConfig`. A reader can
easily think the docs are open in production. The rule is harmless (the paths 404), but code that
is only safe because of a setting somewhere else needs a comment, or the next person "fixes" it.

### Commands

```bash
SPRING_PROFILES_ACTIVE=prod ./mvnw spring-boot:run   # run as production does
docker compose up --build                            # Compose defaults to prod
```

Look for `The following 1 profile is active: "prod"` in the startup log. No line like that means
no profile is active and you are running dev settings.

---

## appointment-service — step 1: a reproducible database ✅

### The idea

**A database nobody can recreate is not part of the project.** `appointment_db` only existed
because someone typed `CREATE DATABASE` by hand inside the running `patient-db` container. It
was in nobody's git history. A fresh clone, a new laptop, or one `docker compose down -v` and
the service simply would not start — and there would be no file to read to find out why.

Now it is `docker compose up -d appointment-db` plus one `.sql` file, from nothing.

### Three things worth remembering

**1. Database-per-service: each service owns its own data.**
Appointments got their own Postgres **container**, not a second database inside `patient-db`.
appointment-service can be migrated, restored from backup or redeployed without anyone
touching patient data, and it is now impossible for one service to quietly read the other's
tables — the usual way two services become one tangled service.

The price is real and worth saying out loud: **a foreign key cannot cross a database.**
`appointments.patient_id` is just a number. Nothing at the database level stops a row pointing
at a patient who does not exist; checking that becomes an API call to patient-service, which is
a later step. We chose that over the alternative — one shared database — because shared tables
are the thing that is impossible to undo later.

**2. `ddl-auto: update` is a slow-motion data loss bug.**
It was set to `update`, which lets Hibernate alter tables to match the Java classes on startup.
Rename `Appointment.appointmentDateTime` to `startsAt` and Hibernate adds a *new empty column*,
leaves every existing appointment's date sitting in the old one, and says nothing. The app
starts fine. You find out weeks later.

It is now `validate`: compare entity to table on startup and **refuse to start** if they
disagree. Flyway's `V1__create_appointments_table.sql` is the only thing that creates the table,
and `validate` is what proves the two still agree — the app booting *is* the check.

**3. `DB_HOST` is a dangerous name when there are two databases.**
There is one `.env` at the repo root, shared by both services. A variable called `DB_HOST` in it
reads as "the database" when there are now two, and the kind of bug that produces — appointments
quietly written into `patient_db` — is not one you spot by reading the file. The variables are
`APPOINTMENT_DB_HOST`, `APPOINTMENT_DB_NAME` and so on, so the name says which database.

The password has **no default** (`${APPOINTMENT_DB_PASSWORD}` with nothing after the colon),
same as `JWT_SECRET`. A working default is worse than no default: it works on your machine, so
nobody notices it shipped.

### Commands

```bash
docker compose up -d appointment-db          # just this service's database (host port 5433)
cd appointment-service && ./mvnw spring-boot:run
```

Look for `Successfully applied 1 migration` in the startup log the first time.

---

## appointment-service — step 2: names are copied, not looked up ✅

**Decision: the appointment row stores `patient_name` and `doctor_name`, copied in at booking
time.** We do not call patient-service to resolve them.

Two reasons, and the second is the real one.

**It is the only option that is cheap.** `patients` is in another database, so a list of
appointments cannot JOIN to it. The alternative is one HTTP call per row — 50 appointments on
screen, 50 calls — and patient-service being down would mean appointments cannot be listed at all.

**It is also the correct answer.** An appointment is a record of something that happened, like a
receipt. A receipt shows the price you actually paid; it does not change when the shop puts the
price up. If a patient marries and is renamed from "Asha Mehta" to "Asha Rao", March's booking
should still read "Asha Mehta" — that is who was booked in that day. A live lookup would silently
rewrite every past booking. The id still points at the live record when you need today's truth.

The word for this is a **snapshot** (or denormalisation): the value as it was, stored next to the
id that points at the value as it is.

**Two things it does not fix, said out loud:**

- The ids are still unverified. `POST /api/appointments` with `doctor_id: 99999` is accepted —
  nothing, here or in the database, checks that doctor exists. Already in the table below.
- A genuine correction does not propagate. Fix a misspelled name in patient-service and rows
  already written here keep the old spelling. Fixing those would be a deliberate update, which we
  have not built.

---

## appointment-service — step 3: it verifies the same tokens, it does not issue them ✅

**Decision: appointment-service shares `JWT_SECRET` with patient-service and checks tokens
itself.** It has no users table, no login endpoint and it never calls patient-service.

Before this, `curl http://localhost:8082/api/appointments` returned every appointment in the
database to anybody who could reach the port. Now the same call without a token gets a 401.

**How it works.** Patient-service signs a token with the shared secret: the `subject` is the
user's email, a `role` claim says ADMIN or DOCTOR. Appointment-service's `JwtAuthFilter` reads
`Authorization: Bearer <token>`, verifies the signature with the same secret, and trusts what is
inside — email becomes the logged-in name, `role` becomes the single `ROLE_ADMIN` or `ROLE_DOCTOR`
authority. A forged or edited token fails the signature check; a token with no `role` claim leaves
the request anonymous rather than logged in with no powers at all.

The filter never rejects anything itself. No token simply means anonymous, and `SecurityConfig`
decides what anonymous may do: preflight `OPTIONS` and the two actuator health URLs are open,
`DELETE /api/appointments/**` needs ADMIN, everything else needs any logged-in staff member.
First matching rule wins, so `anyRequest()` stays last.

**Why not ask patient-service?** A call per request would make every appointment page depend on
patient-service being up, and add a round trip to every request. Verifying a signature is local
and takes microseconds. The cost is a shared secret: rotating `JWT_SECRET` now means restarting
both services together.

**The trade-off we accepted.** Patient-service loads the user row on every request, so disabling
an account locks it out instantly. Appointment-service has no users table to look in — it believes
the token. Disable a doctor at 10:00 and their already-issued token still books appointments until
it expires, up to 60 minutes later. Patients data is already closed to them; appointments are not.
The real fix is short-lived tokens plus a revocation list, which is stage 6 work. It is in the
table below.

---

## appointment-service — step 4: a doctor sees everything, changes only their own ✅

**The policy.** Any logged-in doctor may read every appointment — the clinic's day is shared
information, and hiding other doctors' slots would make the schedule useless. But a doctor may
only *change* appointments that are theirs: their own status updates, their own edits, and new
bookings only for themselves. ADMIN keeps full control, including delete.

Before this, any doctor could mark any other doctor's appointment CANCELLED. Dr Rao opens the
list at 09:00, picks the wrong row, and Dr Mehta's 11:00 patient is cancelled with nothing in
the response to say it was not Dr Rao's to touch.

**How a service with no doctors table knows who you are.** Appointment-service has no users and
no doctor profiles — it cannot look up "which doctor is this email?". So patient-service puts the
answer in the token. At login, if the user is a DOCTOR, `AuthService` looks up their
`doctor_profiles.id` and `JwtService` adds it as a `doctorId` claim. ADMINs have no doctor
profile, so the claim is simply absent. Appointment-service's `JwtAuthFilter` reads the claim and
carries it on the authentication; `CurrentUser` hands the service layer three things: the email,
whether the caller is ADMIN, and the `doctorId` (null when there is none).

`AppointmentService` then does the check in one place: ADMIN passes; a doctor passes only when
the appointment's `doctor_id` equals their own; a doctor with no `doctorId` claim is **denied**,
not waved through. Failing closed matters — the absent claim is exactly what an ADMIN token and a
profile-less doctor token have in common, and only the role tells them apart.

**Why the claim beats asking patient-service.** The alternative is a call to patient-service on
every write: "what is the doctor id for this email?". That is a network round trip on the hot
path, and it makes every status change fail when patient-service is down — the same two costs we
rejected in step 3. The claim travels in a signature-protected token we already parse, so the
check costs nothing and stays local. The price is that the id is fixed when the token is issued.

**Consequence worth saying out loud: tokens issued before this change carry no `doctorId` claim.**
Those doctors will be denied every modification until their token expires. Doctors must log in
again after this deploy. Nothing breaks for reads.

**The frontend only dims buttons.** `useAuth()` exposes `doctorId`, decoded straight from the
token's middle segment (no library — it is display-only). The status dropdown is disabled on rows
that are not yours, and the booking form locks the doctor to you. All of it is UX: delete the
`disabled` attribute in devtools and the server still answers 403.

---

## Paging — patients and appointments ✅

**The problem.** `GET /api/patients` and `GET /api/appointments` returned every row.
With 50,000 patients that is 50,000 objects built in memory and a ~20 MB response for a
screen showing twenty names. Appointments are worse: they grow every day and never stop,
roughly 75,000 rows a year for a twenty-doctor clinic.

**Both endpoints now return 20 rows at a time, capped at 100.** The cap is the part that
makes it real — without it, `?size=1000000` is just the old bug with extra steps.

**Search and filtering had to move with it.** Once the browser holds 20 rows it can no
longer filter the set itself; it would filter those 20 and look like it worked. So search,
the filter chips and the stat-card counts are all server-side now, with a `/stats`
endpoint on each service for the card numbers.

**Why Specifications.** The patients query has three independent dimensions — role
visibility, the filter chip, the search text. Hand-writing that means hand-writing a
matching count query too, and if the two drift the server reports one total while showing
a different set. For a doctor that count also leaks how many patients exist that they
cannot see. Spring Data generates both queries from the same `Specification`, so they
cannot disagree.

**Why `id` is always the last sort key.** Page 1 and page 2 are separate queries. With
tied `lastName` values the database may order the tied group differently each time, so a
row can appear on both pages or neither. A unique final key makes the order total.

**Appointments: ordering is not enough, you need a starting point.** Ascending by date
over two years of history puts 2024 on page one. When the caller sends neither `from` nor
`sort`, `from` defaults to now, so page one is today onward. An explicit `from` or `sort`
means the caller wants history and the default steps aside. The frontend names the active
window in words, because a default that silently hides data is indistinguishable from a
bug.

**A real bug found on the way.** `GET /api/appointments` documented "patientId wins if
both are sent", so asking for one patient *with* one doctor silently ignored the doctor
and returned that patient's appointments with everybody. The two now intersect.

**V2 indexes `appointment_date_time`**, which is both the default sort column and the
column every default request filters on, in a table that grows without limit.

**What is still slow.** Search is `lower(col) like '%x%'`, and a leading wildcard cannot
use a normal index, so it is a sequential scan. Fine at a few thousand rows; past that it
needs a `pg_trgm` GIN index, which is a migration we have not written. Patient rows also
still resolve `doctor.user.fullName` lazily, so a page can issue up to 20 extra selects —
unbounded before, capped at 100 now.

---

## Known problems to fix

| What | Where | Stage |
|---|---|---|
| **Search cannot use an index** — `like '%x%'` is a sequential scan on both services; needs a `pg_trgm` GIN index | `PatientSpecifications.java`, `AppointmentSpecifications.java` | 5 |
| **N+1 on the patient list** — each row lazily loads its doctor's user to read `fullName`, so a page costs up to 20 extra selects | `PatientResponse.from` | 5 |
| A **disabled account's token still works** against appointment-service until it expires (up to 60 min) — no users table to check `enabled` | `appointment-service/.../security/JwtAuthFilter.java` | 6 |
| Server does not reject **disabled doctors** or **overlapping double-bookings** on appointment create/update | `AppointmentService.java` | 4 |
| No limit on login attempts | `/api/auth/login` | 6 |
| Can't log a user out before their token expires | `JwtService` | 6 |
| Two people editing one patient — last save silently wins | `Patient.java` | 4 |
| `GET /api/audit-logs` returns the latest 100 with no way to reach page 2, so older history is unreachable | `AuditLogController.java` | 5 |
| No database backup | — | 7 |
