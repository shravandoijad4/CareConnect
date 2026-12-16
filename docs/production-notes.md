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

## Known problems to fix

| What | Where | Stage |
|---|---|---|
| `GET /api/patients` returns **every** patient, no limit | `PatientController.java:47` | 4 |
| No limit on login attempts | `/api/auth/login` | 6 |
| Can't log a user out before their token expires | `JwtService` | 6 |
| Two people editing one patient — last save silently wins | `Patient.java` | 4 |
| No database backup | — | 7 |
