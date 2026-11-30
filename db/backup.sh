#!/usr/bin/env bash
# One-command local DB backup — the belt to the sheets' suspenders. The sheets +
# correction files can REBUILD the data, but they can't restore your per-row REVIEW
# decisions; a pg_dump captures everything (schema + data + flyway history). Run it after
# a review session or before anything risky. Output lands in ./backups/ (gitignored —
# real financial data). Keeps the most recent 14.
#
# Restore (into a WIPED volume, BEFORE the first app boot so Flyway sees the restored
# history and no-ops instead of re-creating the schema):
#   docker compose up -d
#   docker exec -i eip-pg psql -U postgres -d eip < backups/eip-<timestamp>.sql
#   cd backend && ./mvnw spring-boot:run     # Flyway validates, schema already present
set -euo pipefail

CONTAINER=${EIP_PG_CONTAINER:-eip-pg}
DIR="$(cd "$(dirname "$0")/.." && pwd)/backups"
mkdir -p "$DIR"
OUT="$DIR/eip-$(date +%Y%m%d-%H%M%S).sql"

docker exec "$CONTAINER" pg_dump -U postgres -d eip > "$OUT"
echo "backup: $OUT ($(du -h "$OUT" | cut -f1))"

# Retain the 14 most recent backups.
ls -1t "$DIR"/eip-*.sql 2>/dev/null | tail -n +15 | xargs -r rm -f
