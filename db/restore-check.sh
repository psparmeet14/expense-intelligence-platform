#!/bin/bash
# Proves the newest iCloud copy restores: loads it into a scratch database, compares it with the
# live one, and removes the scratch database. The live database is only read.
#   ./db/restore-check.sh
set -euo pipefail

CONTAINER=${EIP_PG_CONTAINER:-eip-pg}
DB=${EIP_DB_NAME:-eip}
CLOUD=${EIP_BACKUP_CLOUD_DIR:-"$HOME/Library/Mobile Documents/com~apple~CloudDocs/Expense backups"}
SCRATCH="eip_restore_check_$$"

NEWEST=$(ls -1 "$CLOUD" 2>/dev/null | grep -E '^eip-[0-9]{4}-[0-9]{2}-[0-9]{2}\.dump$' | sort | tail -1 || true)
[ -n "$NEWEST" ] || { echo "no backup found in: $CLOUD"; exit 1; }
echo "checking $NEWEST, saved $(date -r "$CLOUD/$NEWEST" '+%a %d %b, %H:%M')"

drop() { docker exec "$CONTAINER" psql -q -U postgres -d postgres -c "DROP DATABASE IF EXISTS $SCRATCH" >/dev/null; }
trap drop EXIT
docker exec "$CONTAINER" psql -q -U postgres -d postgres -c "CREATE DATABASE $SCRATCH"
docker exec -i "$CONTAINER" pg_restore -U postgres -d "$SCRATCH" --exit-on-error < "$CLOUD/$NEWEST"

# Every table's row count, and the money: entries, totals and split items.
summary() {
  docker exec -i "$CONTAINER" psql -U postgres -d "$1" -v ON_ERROR_STOP=1 -tA -F ' ' <<'SQL'
SELECT 'entries,', source || ':', count(*), 'totalling', sum(amount), 'up to', max(txn_date) FROM transactions GROUP BY source ORDER BY source;
SELECT 'split items:', count(*), 'totalling', coalesce(sum(amount), 0) FROM transaction_items;
SELECT 'rows in', table_name || ':', (xpath('/row/n/text()', query_to_xml(format('SELECT count(*) AS n FROM %I', table_name), false, true, '')))[1]
FROM information_schema.tables WHERE table_schema = 'public' AND table_type = 'BASE TABLE' ORDER BY table_name;
SQL
}
LIVE=$(summary "$DB")
COPY=$(summary "$SCRATCH")
if [ "$LIVE" = "$COPY" ]; then
  echo "$COPY"
  echo "OK: the copy restores, and matches the live database exactly."
else
  echo "The copy restores, but differs from the live database (< live, > copy):"
  diff <(echo "$LIVE") <(echo "$COPY") || true
  echo "If you changed something since it was saved, run ./db/backup-daily.sh and check again."
  exit 1
fi
