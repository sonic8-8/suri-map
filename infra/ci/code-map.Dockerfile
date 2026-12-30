# Select Tests CI in hetzner.Jenkinsfile runs select-tests.py in this image.
ARG BACKEND_TEST_IMAGE
ARG FRONTEND_TEST_IMAGE

FROM ${BACKEND_TEST_IMAGE} AS backend
FROM ${FRONTEND_TEST_IMAGE} AS frontend
# JvmExtractor.java needs the JDK 25 Class-File API.
FROM eclipse-temurin:25-jdk AS jdk
FROM node:22-bookworm-slim AS node

# Backend tests can be reached through mock-112's API, so the map needs its classes too.
FROM gradle:8.14.3-jdk17 AS mock-112
WORKDIR /mock-112
COPY mock-112 .
RUN gradle --no-daemon testClasses

FROM python:3.13-bookworm
COPY --from=jdk /opt/java/openjdk /opt/java/openjdk
COPY --from=node /usr/local/bin/node /usr/local/bin/node
ENV PATH=/opt/java/openjdk/bin:$PATH

# docker cp keeps the Jenkins user's uid on .git, and git refuses a repository owned by another user.
ENV GIT_CONFIG_COUNT=1 GIT_CONFIG_KEY_0=safe.directory GIT_CONFIG_VALUE_0=/repo

WORKDIR /repo
RUN mkdir /selection
COPY --from=backend /workspace/build/classes backend/build/classes
COPY --from=mock-112 /mock-112/build/classes mock-112/build/classes
# Without every package's types, calls through library types are missing from the map and tests are missed.
COPY --from=frontend /app/node_modules frontend/node_modules
