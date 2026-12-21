# syntax=docker/dockerfile:1
#
# Two-stage build for the React frontend.
#
#   Stage "build" : Node + npm turn TypeScript/JSX into plain static files. Thrown away.
#   Stage "serve" : nginx + those static files only. No Node, no npm, no node_modules (~50MB).
#
# React is not "running" in production - it compiled down to files that a web server hands out.

# ---------------------------------------------------------------------------
# Stage 1: build
# ---------------------------------------------------------------------------
FROM node:22-alpine AS build
WORKDIR /build

# Lockfile first, for the same layer-caching reason as the backend's pom.xml:
# dependencies change rarely, source changes constantly.
COPY package.json package-lock.json ./

# "npm ci" not "npm install":
#   ci installs EXACTLY what package-lock.json pins and fails if package.json disagrees.
#   install may silently upgrade packages, so two builds of the same commit can differ.
#   Reproducible builds are a production requirement, not a preference.
RUN npm ci

COPY . .

# Vite replaces import.meta.env.VITE_* with literal strings AT BUILD TIME.
# That means the API URL is frozen into the JS bundle here and CANNOT be changed later
# with a runtime environment variable - so it has to arrive as a build argument.
ARG VITE_API_BASE_URL=http://localhost:8081
ENV VITE_API_BASE_URL=$VITE_API_BASE_URL
ARG VITE_APPOINTMENTS_API_BASE_URL=http://localhost:8082
ENV VITE_APPOINTMENTS_API_BASE_URL=$VITE_APPOINTMENTS_API_BASE_URL

# Runs "tsc -b && vite build" -> outputs static files into /build/dist
RUN npm run build

# ---------------------------------------------------------------------------
# Stage 2: serve
# ---------------------------------------------------------------------------
FROM nginx:1.27-alpine AS serve

# Our config replaces nginx's default site (see nginx.conf for what it does).
COPY nginx.conf /etc/nginx/conf.d/default.conf

# Only the compiled output crosses over. No source code, no node_modules, no Node runtime.
COPY --from=build /build/dist /usr/share/nginx/html

EXPOSE 80

# nginx daemonises by default; a container's main process must stay in the foreground,
# or Docker sees the process exit and considers the container finished.
CMD ["nginx", "-g", "daemon off;"]
