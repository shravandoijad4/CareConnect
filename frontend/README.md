# CareConnect Frontend

Vite + React + TypeScript UI for the patient service.

## Run
1. Start the backend on http://localhost:8081 (CORS must allow http://localhost:5173).
2. `cp .env.example .env` (optional; default API base is `http://localhost:8081`)
3. `npm install`
4. `npm run dev` -> http://localhost:5173

`npm run build` type-checks and produces `dist/`.

## Features
Patient list with search, add/edit modal with validation and server error display, delete with confirmation, and an Audit log page (`GET /api/audit-logs`, optional entityType/entityId filters).
