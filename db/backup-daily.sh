#!/bin/bash
# The automatic backup (Phase 13.4). Once expenses are logged in the app, the database is the
# only copy of them, so this runs every hour the Mac is on (db/install-backup.sh sets that up).
#
#   - One file a day, eip-YYYY-MM-DD.dump, replaced each hour: at most an hour of entries at risk.
#   - Written to a temporary file and read back in full before it replaces the day's file, so a
#     bad run never spoils a good copy.
#   - An emptied database never replaces a good copy: that's refused, with a notification. When
#     some entries are missing, the earlier copy stays too, as eip-YYYY-MM-DD-before-HHMMSS.dump.
#   - Kept in backups/daily/ (gitignored: real financial data) and copied to iCloud Drive; the
#     newest 30 days in each. db/backup.sh's hand-made copies are separate and never touched.
#   - Docker or Postgres not running means nothing new was logged: skipped quietly. Any other
#     failure shows a Mac notification, at most once a day.
#
# Check that a copy really restores:  ./db/restore-check.sh
set -uo pipefail
export PATH="/usr/local/bin:/opt/homebrew/bin:$PATH"   # launchd starts with a bare PATH

CONTAINER=${EIP_PG_CONTAINER:-eip-pg}
DB=${EIP_DB_NAME:-eip}
LOCAL=${EIP_BACKUP_DIR:-"$(cd "$(dirname "$0")/.." && pwd)/backups/daily"}
CLOUD=${EIP_BACKUP_CLOUD_DIR:-"$HOME/Library/Mobile Documents/com~apple~CloudDocs/Expense backups"}
KEEP=30

TODAY=$(date +%F)
FILE="eip-$TODAY.dump"
say() { echo "$(date '+%F %T')  $*"; }

fail() {
  say "FAILED: $1"
  local marker="$LOCAL/.notified-$TODAY"
  if [ ! -e "$marker" ]; then
    rm -f "$LOCAL"/.notified-* 2>/dev/null
    touch "$marker" 2>/dev/null
    ${EIP_NOTIFY:-osascript -e} "display notification \"$1\" with title \"Expense backup failed\"" >/dev/null 2>&1
  fi
  exit 1
}

DAY='^eip-[0-9]{4}-[0-9]{2}-[0-9]{2}\.dump$'
BEFORE='^eip-[0-9]{4}-[0-9]{2}-[0-9]{2}-before-[0-9]{6}\.dump$'

# The newest $KEEP day files in a folder, and as many "before" ones; anything else is left alone.
prune() {
  local kind
  for kind in "$DAY" "$BEFORE"; do
    ls -1 "$1" | grep -E "$kind" | sort -r | tail -n +$((KEEP + 1)) |
      while read -r old; do rm -f "$1/$old"; done
  done
}

# How many entries a copy holds, and how many of them were made in the app: "1449 12". Fails if it
# can't be read. In a dump, a table is a COPY line naming its columns, then a line per row, then "\.".
entries() {
  docker exec -i "$CONTAINER" pg_restore --data-only -t transactions -f - < "$1" 2>/dev/null | LC_ALL=C awk -F '\t' '
    !rows && /^COPY [^ ]*transactions \(/ {
      sub(/^[^(]*\(/, ""); sub(/\).*/, "")
      n = split($0, column, /, /); for (i = 1; i <= n; i++) if (column[i] == "source") source = i
      rows = 1; next
    }
    rows && $0 == "\\." { rows = 0 }
    rows { all++; if ($source == "app") app++ }
    END { print all + 0, app + 0 }'
}

if ! docker exec "$CONTAINER" pg_isready -q -U postgres -d "$DB" >/dev/null 2>&1; then
  say "skipped: the database isn't running, so there's nothing new to back up"
  exit 0
fi

mkdir -p "$LOCAL" || fail "Can't create the backup folder on this Mac."
TMP="$LOCAL/.partial-$$"
trap 'rm -f "$TMP"' EXIT

docker exec "$CONTAINER" pg_dump -U postgres -d "$DB" -Fc > "$TMP" || fail "The database couldn't be copied."
# Reads the whole file, not just its table of contents: a cut-off copy fails here.
docker exec -i "$CONTAINER" pg_restore -f /dev/null < "$TMP" 2>/dev/null || fail "The new copy can't be read back."

# Compare it with the newest copy in each folder before touching either. Nothing to compare with
# (a first backup) is fine; a copy that can't be read counts as one worth keeping.
read -r all app <<< "$(entries "$TMP")"
KEEP_EARLIER=()
for folder in "$LOCAL" "$CLOUD"; do
  newest=$(ls -1 "$folder" 2>/dev/null | grep -E "$DAY" | sort | tail -1)
  [ -n "$newest" ] || continue
  was=$(entries "$folder/$newest") || was="unknown unknown"
  read -r was_all was_app <<< "$was"
  if [ "$all" = 0 ] && [ "$was_all" != 0 ]; then
    fail "The database has no expenses in it, so the last good copy was kept."
  fi
  if [ "$newest" = "$FILE" ] && { [ "$was_all" = unknown ] || [ "$all" -lt "$was_all" ] || [ "$app" -lt "$was_app" ]; }; then
    KEEP_EARLIER+=("$folder")
  fi
done
for folder in ${KEEP_EARLIER[@]+"${KEEP_EARLIER[@]}"}; do
  earlier="${FILE%.dump}-before-$(date +%H%M%S).dump"
  mv "$folder/$FILE" "$folder/$earlier" || fail "The earlier copy couldn't be kept, so nothing was replaced."
  say "some entries are gone since the last copy, so that one is kept as $earlier"
done

mv -f "$TMP" "$LOCAL/$FILE" || fail "The new copy couldn't be saved on this Mac."
prune "$LOCAL"

mkdir -p "$CLOUD" 2>/dev/null && cp "$LOCAL/$FILE" "$CLOUD/.partial-$FILE" 2>/dev/null \
  && mv -f "$CLOUD/.partial-$FILE" "$CLOUD/$FILE" 2>/dev/null \
  || fail "Saved on this Mac, but it couldn't be copied to iCloud Drive."
prune "$CLOUD"

# When the last good copy was made. (A database from before V8 has nowhere to note it.)
docker exec "$CONTAINER" psql -q -U postgres -d "$DB" -c "DO \$\$ BEGIN
  IF EXISTS (SELECT 1 FROM information_schema.columns
             WHERE table_name = 'user_profile' AND column_name = 'last_backup_at') THEN
    UPDATE user_profile SET last_backup_at = now() WHERE id = 1;
  END IF; END \$\$" >/dev/null 2>&1 || say "note: the time of this backup couldn't be recorded"

say "saved $FILE ($(du -h "$LOCAL/$FILE" | cut -f1 | tr -d ' ')) here and in iCloud Drive"
