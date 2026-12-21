# Multi-stage: build with the full JDK, ship a slim runtime.
# Used by Render (or Fly.io) in deployment phase 1b.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace

# Copy the wrapper and build scripts first and download every jar in a layer of its own,
# so a source-only change reuses the cached jars instead of downloading them again.
# No "|| true": a failed download must fail here, not be cached as a success and leave
# every jar to be fetched again in the bootJar step below.
COPY gradlew ./
COPY gradle ./gradle
COPY settings.gradle.kts build.gradle.kts ./
RUN chmod +x gradlew && ./gradlew resolveDependencies --no-daemon

COPY src ./src
RUN ./gradlew bootJar --no-daemon -x test

FROM eclipse-temurin:21-jre AS runtime
WORKDIR /app

# Never run as root.
RUN groupadd --system dailyforge && useradd --system --gid dailyforge dailyforge \
 && chown dailyforge:dailyforge /app
USER dailyforge

COPY --from=build --chown=dailyforge:dailyforge /workspace/build/libs/*.jar app.jar

# Container-aware heap sizing; the free tiers are small and the default guess is not.
# TieredStopAtLevel=1: only the quick compiler. On the free plan's sliver of one CPU the
# optimising compiler fought startup for the core; without it the app started in half the
# time (measured on one core, 2026-12-21). Peak speed is lower, which this traffic never needs.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75 -XX:+UseSerialGC -XX:TieredStopAtLevel=1"

# Class Data Sharing: unpack the jar, start the app once at build time and save the loaded
# classes to app.jsa, so a real start maps them instead of loading them one by one. The
# training run stops as soon as the context is built (spring.context.exit=onRefresh) and
# never needs a database: Flyway is off for it, Hibernate reads no metadata in prod, and the
# placeholder settings below exist only to satisfy the prod profile. Nothing connects.
RUN java -Djarmode=tools -jar app.jar extract --destination application && rm app.jar \
 && cd application \
 && SPRING_PROFILES_ACTIVE=prod \
    DATABASE_URL=jdbc:postgresql://localhost:1/training DATABASE_USERNAME=training DATABASE_PASSWORD=training \
    CORS_ALLOWED_ORIGINS=http://localhost DAILYFORGE_AUTH_JWT_SECRET=build-time-training-only-0123456789abcdef \
    java $JAVA_OPTS -XX:ArchiveClassesAtExit=app.jsa -Dspring.context.exit=onRefresh -Dspring.flyway.enabled=false \
         -jar app.jar

WORKDIR /app/application

EXPOSE 8080

# Liveness, not /actuator/health: the full endpoint checks the datasource, and polling it
# every 30 seconds would keep the metered Neon database from ever suspending.
HEALTHCHECK --interval=30s --timeout=3s --start-period=40s --retries=3 \
  CMD ["sh", "-c", "wget -qO- http://localhost:8080/actuator/health/liveness || exit 1"]

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -XX:SharedArchiveFile=app.jsa -jar app.jar"]
