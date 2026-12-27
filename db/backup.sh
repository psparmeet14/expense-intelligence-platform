#!/usr/bin/env bash
# One-command local DB backup, by hand: run it before anything risky. The hourly one is
# db/backup-daily.sh. A pg_dump captures everything (schema + data + flyway history). Output
# lands in ./backups/ (gitignored — real financial data). Keeps the most recent 14.
#
# Restore: db/README.md, "Restore".
set -euo pipefail

CONTAINER=${EIP_PG_CONTAINER:-eip-pg}
DIR="$(cd "$(dirname "$0")/.." && pwd)/backups"
mkdir -p "$DIR"
OUT="$DIR/eip-$(date +%Y%m%d-%H%M%S).sql"

docker exec "$CONTAINER" pg_dump -U postgres -d eip > "$OUT"
echo "backup: $OUT ($(du -h "$OUT" | cut -f1))"

# Retain the 14 most recent backups.
ls -1t "$DIR"/eip-*.sql 2>/dev/null | tail -n +15 | xargs -r rm -f
