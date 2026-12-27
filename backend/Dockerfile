# Runtime-only image: the jar is built OUTSIDE this Dockerfile (locally or in CI) and
# copied in. Deliberate: the demo droplet has 1 GB RAM — a Maven build stage would OOM
# there, and building on the laptop/CI is faster anyway. Build context = backend/.
#
#   ./mvnw -DskipTests package
#   docker buildx build --platform linux/amd64 -t eip-backend:latest backend/
FROM eclipse-temurin:21-jre-jammy

RUN useradd --system --no-create-home eip
USER eip

COPY target/eip-*.jar /app/eip.jar

# Heap capped for the 1 GB droplet (Postgres + Caddy share the box; swap is the backstop).
ENV JAVA_TOOL_OPTIONS="-Xmx320m -XX:MaxMetaspaceSize=128m"

# The app listens on 127.0.0.1 by default; Caddy reaches it from another container. The compose file
# publishes no port for it, so this opens nothing to the internet.
ENV SERVER_ADDRESS=0.0.0.0

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/eip.jar"]
