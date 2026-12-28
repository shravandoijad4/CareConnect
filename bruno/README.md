# CareConnect API collection (Bruno)

Every request goes through the **API gateway** on `:8080`, so the collection exercises the same
path production traffic takes. Switch to the `Direct` environment to bypass the gateway.

## In the Bruno app

Open this folder: **Collection → Open Collection → `bruno/`**, pick the **Local** environment,
run **Auth → Login**. Its post-response script saves the JWT into the `token` variable, and every
other request inherits collection-level bearer auth from `collection.bru`.

## Headless, for CI

```bash
cd bruno
npm install
npm run api:test          # through the gateway
npm run api:test:direct   # straight at patient-service
npm run api:test:ci       # also writes results.xml and results.json
```

`bru run` exits non-zero when any assertion fails, so CI fails on a broken endpoint.

Credentials come from `bruno/.env` (git-ignored), which mirrors `ADMIN_EMAIL` and `ADMIN_PASSWORD`
from the root `.env`. Recreate it after changing the admin password:

```bash
grep -E "^(ADMIN_EMAIL|ADMIN_PASSWORD)=" ../.env > .env
```

## Variables

| Variable | Set by | Used by |
|---|---|---|
| `gatewayUrl`, `eurekaUrl` | environment file | all requests |
| `adminEmail`, `adminPassword` | `bruno/.env` via `process.env` | Auth → Login |
| `token`, `role` | Auth → Login script | collection auth, Delete appointment test |
| `patientId`, `patientName` | List / Create patient scripts | patient and appointment requests |
| `doctorId`, `doctorName` | List / Create doctor scripts | doctor and appointment requests |
| `appointmentId` | List / Book appointment scripts | appointment requests |

Run **List patients** and **List doctors** once to fill the ids the appointment requests need.

## Folder order and what runs automatically

Folders run in `seq` order: **Auth → Patients → Doctors → Appointments → Audit → Cleanup → Health**.
Login must go first because every later request needs its token, and `Cleanup` must go last because
appointment-service calls patient-service to resolve the patient name — delete the patient first and
booking fails.

`Manual/` is deliberately left out of `npm run api:test`. It holds requests that create accounts,
disable a doctor, or only make sense when logged in as a doctor. Run those by hand in the app.

The suite is repeatable: `Create patient` generates a unique email each run and `Cleanup` deletes
what it created, so it can run as often as you like without piling up rows.

Only `Create patient` and `Book appointment` set the ids that the delete steps use. The list requests
deliberately do **not**, so a failed create can never arm a delete against a row that was already there.

## Health checks

`Health/` uses the gateway's discovery-locator paths (`/patient-service/actuator/health`), because
`/actuator/health` on `:8080` is the gateway's own health, not a service's. The Eureka check
asserts both services are registered and UP.

## Role notes

- `Appointments → Delete appointment` succeeds only for an ADMIN token; a DOCTOR gets 403. Its test
  asserts whichever is correct for the logged-in role.
- A DOCTOR may only book or modify appointments whose `doctorId` matches their own `doctorId` claim.
- `Audit → List audit logs` and `Users → Create staff user` are ADMIN-only.
