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

### Stage 1 — Database only

- New `clinics` table (id, name, slug, created_at, enabled).
- Add nullable `clinic_id` to users, doctor_profiles, patients, audit_logs. Separate
  migration in appointment-service for appointments.
- Insert one default clinic and assign every existing row to it, then make the columns
  `NOT NULL`.
- Replace the unique constraints as described above.
- Nothing reads `clinic_id` yet; behaviour is unchanged.

**Done when:** the app starts, `ddl-auto: validate` passes, every existing test passes and
no row has a null clinic.

### Stage 2 — Put the clinic in the token

- `JwtService` adds a `clinic_id` claim at login.
- `JwtAuthFilter` reads it into the request context, beside `doctorId`.
- Still nothing filters by it.

**Done when:** a decoded token shows the claim.
**Consequence:** tokens issued before this have no clinic, so everyone must log in again.

### Stage 3 — Enforce it in patient-service

- Every read filters by the clinic from the token.
- Every write stamps `clinic_id` from the token, never from the request body.
- `AdminSeeder` seeds into the default clinic.

**Done when:** a test with two clinics proves clinic A's doctor gets 404 for clinic B's
patient — by id, by search, and in the stats counts. This is the single most important test
in the project.

### Stage 4 — Enforce it in appointment-service

- Reads filter by clinic; bookings stamp it.
- Feign calls already forward the caller's token, so the clinic travels with them.

**Done when:** the same two-clinic test passes for appointments, including the name
resolution path at booking time.

### Stage 5 — Row-Level Security

- Postgres policies on every tenant table, keyed off a session variable the application
  sets per request.
- This is the layer people skip. Do not.

**Done when:** removing an application filter on purpose still returns no cross-clinic rows.

### Stage 6 — Onboarding a clinic

- A script, not a public endpoint, that creates a clinic and its first admin.
- Public self-signup can come later; an endpoint that creates tenants is an endpoint worth
  attacking.

**Done when:** a second clinic can be created, its admin logs in and sees an empty patient
list.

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

- **Who may create clinics?** A platform-level role, or ops-only script access? Stage 6
  assumes script-only.
- **What happens when a clinic leaves?** Data export and deletion are a legal obligation,
  not a feature. Not yet designed.
- **Per-clinic settings** (branding, working hours, appointment length) are not in this
  plan. They belong on the `clinics` table when the need is real.
