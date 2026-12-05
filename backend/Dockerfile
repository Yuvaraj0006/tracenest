# ── Stage 1: Build Spring Boot application with Maven & Java 21 ────────────────
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build

# Copy dependency manifest first for better layer caching
COPY pom.xml ./
RUN mvn -B -ntp dependency:go-offline

# Copy application source and package JAR (tests are run in CI / verification step)
COPY src ./src
RUN mvn -B -ntp package -DskipTests

# ── Stage 2: Minimal non-root Java 21 JRE runtime ──────────────────────────────
FROM eclipse-temurin:21-jre-alpine AS runtime
WORKDIR /app

# Install curl strictly for container health checks
RUN apk add --no-cache curl \
    && addgroup -g 1001 -S tracenest \
    && adduser -u 1001 -S tracenest -G tracenest

COPY --from=builder --chown=tracenest:tracenest /build/target/tracenest-backend-*.jar /app/app.jar

USER tracenest:tracenest

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=45s --retries=3 \
    CMD curl -fsS http://localhost:8080/api/actuator/health || exit 1

ENTRYPOINT ["java", "-XX:+UseContainerSupport", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
