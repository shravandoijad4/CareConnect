# syntax=docker/dockerfile:1
#
# Two-stage build for patient-service.
#
#   Stage "build"   : has the JDK + Maven, compiles the code, produces app.jar. Thrown away.
#   Stage "runtime" : has only a JRE + the jar. This is what ships (~250MB instead of ~800MB).
#
# Build it from the repo root with:  docker build -t careconnect/patient-service ./patient-service

# ---------------------------------------------------------------------------
# Stage 1: build
# ---------------------------------------------------------------------------
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /build

# Copy ONLY the build descriptor and the Maven wrapper first.
# Why: Docker caches each step. Dependencies change rarely, source code changes constantly.
# Downloading dependencies in its own early step means editing a .java file re-uses that
# cached layer instead of re-downloading every jar.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B dependency:go-offline

# Now the source. Any change below this line invalidates only these last two steps.
COPY src/ src/

# -DskipTests on purpose: tests run in CI (Stage 3), not during the image build.
# Tests here would need a Docker daemon inside Docker for Testcontainers, and would make
# every deploy slower. An image build packages; it does not verify.
RUN ./mvnw -B -DskipTests package

# ---------------------------------------------------------------------------
# Stage 2: runtime
# ---------------------------------------------------------------------------
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

# Containers run as root unless told otherwise. If the app is ever exploited, root inside
# the container is a far better launchpad for attacking the host than an unprivileged user.
RUN addgroup -S spring && adduser -S spring -G spring

# --chown so the app user owns its own jar. Only the built artifact crosses from the build
# stage: no source code, no Maven, no compiler ends up in the shipped image.
COPY --from=build --chown=spring:spring /build/target/*.jar app.jar

USER spring

# Documentation only: EXPOSE does not publish anything. docker-compose.yml does the publishing.
EXPOSE 8081

# MaxRAMPercentage: the JVM's default heap is a conservative fraction of available memory.
#   On a 512MB cloud instance that wastes most of the RAM you pay for.
#   75% leaves room for metaspace, thread stacks and the OS.
# -XX:+ExitOnOutOfMemoryError: die immediately instead of limping along in a broken state,
#   so the orchestrator restarts a healthy instance. Crash fast beats degrade silently.
ENTRYPOINT ["java", \
    "-XX:MaxRAMPercentage=75.0", \
    "-XX:+ExitOnOutOfMemoryError", \
    "-jar", "app.jar"]
