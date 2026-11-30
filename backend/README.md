# Backend (Spring Boot) — Phase 1 read-only API

Read-only REST API over the Phase 0 Postgres store. Java 21, Spring Boot 3.5,
Spring Data JPA.

## Run
```bash
docker compose up -d          # from repo root — starts Postgres on :5433
cd backend && ./mvnw spring-boot:run   # API on :8080
```
Config lives in `src/main/resources/application.yml` (env-overridable:
`EIP_DB_HOST/PORT/NAME/USER/PASSWORD`). Defaults match the compose DB.

## Test
```bash
./mvnw test
```
One command runs everything: service unit tests (no DB), the `@WebMvcTest`
contract tests (mocked service), and the Testcontainers repository integration
tests (their own throwaway Postgres — **independent of the compose DB**).

### Docker config for the integration tests
The Testcontainers tests need a reachable Docker daemon. Two pieces make that work:

**Portable — already committed in `pom.xml` (Surefire), nothing to do:**
- `-Dapi.version=1.41` (argLine) — pins the Docker Engine API version.
  docker-java otherwise negotiates `1.32`, which modern engines (Docker 20.10+,
  Rancher Desktop) reject with *"client version 1.32 is too old"*.
- `TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock` — the path the
  Ryuk reaper bind-mounts. This is the in-VM socket path and is already correct
  on Docker Desktop / Colima / native Linux, so it's a no-op there; on Rancher
  Desktop it avoids trying to mount the un-mountable host path `~/.rd/docker.sock`.

**Machine-level — only Rancher Desktop users, NOT in the repo:**
Rancher's socket isn't at the default `/var/run/docker.sock` and `DOCKER_HOST`
is unset, so Testcontainers can't find the daemon. Create
`~/.testcontainers.properties` with your socket path (absolute — properties
files don't expand `~` or `$HOME`):
```properties
docker.host=unix:///Users/<you>/.rd/docker.sock
```
Docker Desktop, Colima, and native-Linux users need **none** of this — default
socket discovery finds `/var/run/docker.sock` on its own.

### CI implication
A CI runner with a standard Docker daemon (socket at `/var/run/docker.sock`,
`DOCKER_HOST` unset or pointing at it) needs **neither** the `~/.testcontainers.properties`
line nor any extra setup — the two committed pom settings are already correct
there, so `./mvnw test` runs the integration tests out of the box. The
machine-level properties file is the *only* Rancher-Desktop-specific bit, and it
stays on the developer's machine, never in the repo or the pipeline. Ryuk is left
**enabled** (we rely on the socket override, not `TESTCONTAINERS_RYUK_DISABLED`),
so orphaned test containers are still reaped in CI.
