# CareConnect Frontend

Vite + React + TypeScript clinic portal talking to the API Gateway.

## Run
1. Start Eureka (`:8761`), the backend services (`patient-service` `:8081`, `appointment-service` `:8082`), and `api-getway` (`:8080`).
2. `cp .env.example .env` (optional; default API base is `http://localhost:8080`).
3. `npm install`
4. `npm run dev` -> http://localhost:5173

`npm run build` type-checks and produces `dist/`.

## Features
Role-aware clinic dashboard with light/dark theme support, Patients (search, filter, claim, add/edit/delete), Doctors (search, filter, profile inspector, admin enable/disable), Appointments (search, status filter, booking, rescheduling, inline status updates), and an Admin-only Audit log timeline.
