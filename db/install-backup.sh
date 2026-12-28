#!/bin/bash
# Runs db/backup-daily.sh every hour, on the hour, as a macOS launch agent. One missed while the Mac
# slept runs when it wakes: launchd makes up for a missed calendar time, but not for a StartInterval.
#   ./db/install-backup.sh          # set it up (again after moving this folder)
#   ./db/install-backup.sh remove   # stop it; the copies already made stay
set -euo pipefail

LABEL=com.eip.backup
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
LOG="$ROOT/backups/daily/backup.log"
xml() { printf '%s' "$1" | sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e 's/>/\&gt;/g'; }

launchctl bootout "gui/$(id -u)/$LABEL" 2>/dev/null || true
if [ "${1:-}" = "remove" ]; then
  rm -f "$PLIST"
  echo "removed: no more automatic backups (the copies already made are still there)"
  exit 0
fi

mkdir -p "$ROOT/backups/daily" "$HOME/Library/LaunchAgents"
cat > "$PLIST" <<PLIST_END
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>$LABEL</string>
  <key>ProgramArguments</key>
  <array><string>/bin/bash</string><string>$(xml "$ROOT/db/backup-daily.sh")</string></array>
  <key>RunAtLoad</key><true/>
  <key>StartCalendarInterval</key><dict><key>Minute</key><integer>0</integer></dict>
  <key>StandardOutPath</key><string>$(xml "$LOG")</string>
  <key>StandardErrorPath</key><string>$(xml "$LOG")</string>
</dict>
</plist>
PLIST_END
plutil -lint -s "$PLIST"
launchctl bootstrap "gui/$(id -u)" "$PLIST"
echo "installed: a backup now, every hour, and on waking if one was missed. Log: $LOG"
