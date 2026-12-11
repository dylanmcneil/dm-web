# syntax=docker/dockerfile:1

# ---- 1. Build Angular ------------------------------------------------------
# Node: keep the major in step with frontend/.nvmrc (CI checks this)
FROM node:26-bookworm-slim@sha256:c54438ba7af5c051f986abcbd084d07111a0c442343f3c27941806a4dddcb57c AS frontend
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

# ---- 2. Build Spring Boot jar (frontend bundled into /static) --------------
FROM eclipse-temurin:25-jdk@sha256:ce2ef9d2d67a68de5e196d4de9d743327c44a10b57fe02ec39f572c652cacfd3 AS backend
WORKDIR /app
COPY gradlew settings.gradle build.gradle gradle.lockfile ./
COPY gradle ./gradle
# Gradle and every dependency jar, in a layer that only rebuilds when the build files change
RUN chmod +x gradlew && ./gradlew --no-daemon -PskipFrontend downloadDependencies
COPY src ./src
COPY --from=frontend /app/frontend/dist/frontend/browser ./frontend/dist/frontend/browser
# Set by CI for releases; shown in the UI and at /actuator/info
ARG APP_VERSION=0.0.0-SNAPSHOT
ARG GIT_COMMIT=local
# Unpacked into app.jar plus lib/: the JVM's AOT cache (below) only works with plain jars on the class path, not
# the jars nested inside a Spring Boot fat jar. `java -jar app.jar` still runs it. (extract names the jar after the
# one it unpacks, hence the copy to app.jar first.)
RUN ./gradlew --no-daemon -PskipFrontend -PappVersion="$APP_VERSION" -PappCommit="$GIT_COMMIT" bootJar -x test \
    && cp "build/libs/web-$APP_VERSION.jar" build/app.jar \
    && java -Djarmode=tools -jar build/app.jar extract --destination build/app

# ---- 3. Runtime ------------------------------------------------------------
FROM eclipse-temurin:25-jre@sha256:4ed132f6832e9804b123e89a849a7b4502756ae64a4ee08ebab939d9d5d0a9fa
WORKDIR /app
# Ubuntu publishes security fixes before the Temurin image is rebuilt with them, so the OS packages are upgraded
# here, and each release ships with them (the daily scan reports any the live image lacks). CI passes the date as
# OS_PACKAGES_DATE, so the build cache reuses this layer for a day at most. pebble (a service manager from the base
# image, a Go binary no package owns) is never used by the app, so it is removed rather than left waiting for a
# rebuilt base image.
ARG OS_PACKAGES_DATE=local
RUN echo "OS packages as of $OS_PACKAGES_DATE" \
    && apt-get update \
    && DEBIAN_FRONTEND=noninteractive apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/* /usr/bin/pebble \
    && useradd --system --uid 1001 spring
COPY --from=backend /app/build/app ./
# Sized for Render's free plan (512 MiB, 0.1 CPU), where 75% heap got the container OOM-killed: the classes of
# Spring, Hibernate and the embedded Kafka broker need ~120 MB of metaspace, plus JIT code and symbols, so
# non-heap memory is ~240 MB, while the live heap is under 100 MB.
# - MaxRAMPercentage=35: a 179 MB heap on 512 MiB, leaving the rest for non-heap memory (~420 MB in all at peak)
# - Xms64m: the AOT cache (below) holds ~8 MB of heap objects that must fit in the heap the JVM starts with. Left to
#   itself the JVM starts with 1/64 of the container, 8 MB on 512 MiB, too small for them, and it then refuses to start
# - UseCompactObjectHeaders: 8-byte object headers (JEP 519), a smaller heap for the same objects
# - TieredStopAtLevel=1 with a 48 MB code cache: C1 only, roughly half the code cache, and a faster start on
#   0.1 CPU. C2 would make long-running hot code a little faster, which this site does not need.
# - ExitOnOutOfMemoryError: exit and let Render restart the app, rather than limp on half-broken
# - MALLOC_ARENA_MAX=2: glibc otherwise opens up to 8 malloc arenas per CPU for busy threads, each holding on to freed memory
# - MaxMetaspaceSize: added below, after the AOT training run
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=35 -Xms64m -XX:+UseSerialGC -XX:+UseCompactObjectHeaders -XX:TieredStopAtLevel=1 -XX:ReservedCodeCacheSize=48m -XX:+ExitOnOutOfMemoryError" \
    MALLOC_ARENA_MAX=2
# AOT cache (JEPs 483, 514, 515): a training run starts the app once, here at build time, and the JVM saves the
# classes it loaded and linked, already parsed, plus method profiles, to app.aot. Every real start maps that file
# instead of loading those classes from the jars again, which roughly halves startup (about 9 s to 4 s on a laptop),
# so a free-plan spin-up is quicker.
# - The run starts the Spring context and exits once it is refreshed (spring.context.exit=onRefresh), before the
#   app serves anything. It uses the default profile (in-memory H2) and the market's embedded Kafka broker, so it
#   needs no database, and loads the broker's classes as production does.
# - The cache only works with the JVM and the jars it was made with, both fixed in this image. If the JVM cannot
#   use it, it does not start ("Unable to use AOT cache"), so the CI smoke tests run the image in Render's 512 MiB.
# - It is made with the same flags the app runs with, apart from MaxMetaspaceSize: with that cap the JVM cannot
#   allocate the buffers it writes the cache from ("Unable to allocate from 'ro' region").
# - BuildKit gives RUN steps OTEL_* variables for its own build tracing (OTEL_EXPORTER_OTLP_ENDPOINT=unix://...),
#   which Spring Boot would take as the app's trace exporter and reject, so they are cleared for this run.
RUN for v in $(env | sed -n 's/^\(OTEL_[A-Z_]*\)=.*/\1/p'); do unset "$v"; done \
    && java -XX:AOTCacheOutput=app.aot -Dspring.context.exit=onRefresh -jar app.jar \
        --server.port=0 --market.enabled=true --market.embedded-broker=true \
    && rm -rf /tmp/*
# MaxMetaspaceSize: a class leak fails with an OutOfMemoryError that names it, not a silent kill
ENV JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTIONS -XX:MaxMetaspaceSize=192m"
USER spring
EXPOSE 8080
ENTRYPOINT ["java", "-XX:AOTCache=/app/app.aot", "-jar", "/app/app.jar"]
