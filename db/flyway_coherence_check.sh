#!/usr/bin/env bash
# Flyway coherence check (Phase 2 Task 2 guardrail): prove a from-scratch Flyway build
# produces the SAME schema as the live baselined DB — i.e. V1__baseline.sql still mirrors
# what the live volume actually had, and no migration has drifted. Run this after adding
# any new V<n>__ migration.
#
# How: build a throwaway `eip_fresh` DB by applying every migration in order (the exact
# SQL Flyway runs), then diff its schema-only dump against the live `eip` dump. Empty
# diff = coherent. Data is never touched.
#
#   ./db/flyway_coherence_check.sh
set -euo pipefail

CONTAINER=${EIP_PG_CONTAINER:-eip-pg}
MIG_DIR="$(cd "$(dirname "$0")/../backend/src/main/resources/db/migration" && pwd)"
FILT='^--|^$|^SET |^SELECT pg_catalog|^\\'
TMP="$(mktemp -d)"
trap 'docker exec "$CONTAINER" psql -U postgres -q -c "DROP DATABASE IF EXISTS eip_fresh WITH (FORCE);" >/dev/null 2>&1; rm -rf "$TMP"' EXIT

docker exec "$CONTAINER" psql -U postgres -q -c "DROP DATABASE IF EXISTS eip_fresh WITH (FORCE);"
docker exec "$CONTAINER" psql -U postgres -q -c "CREATE DATABASE eip_fresh;"

# Apply migrations in Flyway order: versioned V1,V2,… ascending, then repeatables (R__).
# (while-read, not for-in-$(ls): the repo path may contain spaces.)
while IFS= read -r f; do
  docker exec -i "$CONTAINER" psql -U postgres -q -d eip_fresh < "$f"
done < <(ls "$MIG_DIR"/V*.sql | sort -V; ls "$MIG_DIR"/R__*.sql | sort)

docker exec "$CONTAINER" pg_dump -U postgres -d eip --schema-only --no-owner \
  --exclude-table=flyway_schema_history 2>/dev/null | grep -vE "$FILT" > "$TMP/live.sql"
docker exec "$CONTAINER" pg_dump -U postgres -d eip_fresh --schema-only --no-owner \
  2>/dev/null | grep -vE "$FILT" > "$TMP/fresh.sql"

if diff "$TMP/live.sql" "$TMP/fresh.sql"; then
  echo "✅ coherent — fresh Flyway build == live baselined schema"
else
  echo "⚠️  DRIFT (above): a migration diverges from the live schema — reconcile before shipping" >&2
  exit 1
fi
