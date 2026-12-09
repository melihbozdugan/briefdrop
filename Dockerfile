# syntax=docker/dockerfile:1

# ---------------------------------------------------------------------------
# Stage 1 - build the executable Spring Boot jar
# ---------------------------------------------------------------------------
FROM eclipse-temurin:17-jdk-jammy AS build

WORKDIR /workspace

# Wrapper + build scripts first so the Gradle distribution is cached in a layer
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle

# gradlew is often checked in with CRLF on Windows; normalise before executing
RUN sed -i 's/\r$//' gradlew \
    && chmod +x gradlew \
    && ./gradlew --no-daemon --version

COPY src ./src

RUN ./gradlew bootJar --no-daemon -x test

# Pick the boot jar only (ignoring any -plain.jar) and give it a stable name
RUN find build/libs -maxdepth 1 -name '*.jar' ! -name '*-plain.jar' -exec cp {} /workspace/app.jar \;

# ---------------------------------------------------------------------------
# Stage 2 - minimal runtime image
# ---------------------------------------------------------------------------
FROM eclipse-temurin:17-jre-jammy AS runtime

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 briefdrop \
    && useradd --system --uid 10001 --gid briefdrop --home-dir /app --shell /usr/sbin/nologin briefdrop

WORKDIR /app

COPY --from=build /workspace/app.jar /app/app.jar

# Upload directory must exist before the bind/volume mount and be writable
# by the unprivileged runtime user.
RUN mkdir -p /app/uploads \
    && chown -R briefdrop:briefdrop /app

ENV JAVA_OPTS="-Xms256m -Xmx1024m" \
    SERVER_PORT=8080

USER briefdrop

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS http://localhost:8080/login || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
