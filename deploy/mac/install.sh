#!/bin/bash
# The app for every day, on this Mac (Phase 13.4 part B; docs/runbooks/phone.md). It installs a copy of
# what's merged to main, outside this folder, and starts it at login, so switching branches here never
# touches it. It answers on this Mac only; Tailscale brings it to the phone.
#   ./deploy/mac/install.sh            # install it, or update it
#   ./deploy/mac/install.sh password   # choose another password; every device signs in again
#   ./deploy/mac/install.sh remove     # stop it and delete it; your expenses stay in the database
#
# OPENAI_API_KEY, when this Terminal has it, is copied into the settings file, which only your Mac user
# can read. The password isn't stored, only its hash.
set -euo pipefail
umask 077

# EIP_LABEL, EIP_HOME_PORT, EIP_TRY_DB, EIP_JAR, EIP_REF and EIP_WAIT are only for trying this script out.
LABEL="${EIP_LABEL:-com.eip.app}"
PORT="${EIP_HOME_PORT:-8090}"
REF="${EIP_REF:-origin/main}"
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
APP="$HOME/Library/Application Support/eip"
LOGS="$HOME/Library/Logs"
SETTINGS="$APP/settings.env"
PLIST="$HOME/Library/LaunchAgents/$LABEL.plist"
SERVICE="gui/$(id -u)/$LABEL"
BUILD=""        # the temporary folder, once there is one
UPDATING=""     # "first" or "update" from stopping the app until the new version has answered

fail() { echo "!! $*" >&2; exit 1; }

# However this ends, Ctrl-C and a closed window included, a version that works is left running.
finish() {
  local code=$?
  trap '' HUP INT TERM
  set +e
  [ -z "$BUILD" ] || rm -rf "$BUILD"
  rm -f "$APP/app.new.jar"
  [ -z "$UPDATING" ] || go_back
  exit "$code"
}
trap finish EXIT
trap 'exit 130' HUP INT TERM

# put FILE: standard input becomes the file, whole or not at all.
put() { cat > "$1.new"; mv "$1.new" "$1"; }
xml() { printf '%s' "$1" | sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e 's/>/\&gt;/g'; }

# setting NAME VALUE: writes one line of the settings file, replacing the old one.
setting() {
  case "$2" in *"'"*|*$'\n'*) fail "$1 can't contain a quote or a line break" ;; esac
  touch "$SETTINGS"
  { grep -v "^$1=" "$SETTINGS" || true; printf "%s='%s'\n" "$1" "$2"; } > "$SETTINGS.new"
  mv "$SETTINGS.new" "$SETTINGS"
}

ask_password() {
  local first second hash
  echo "Choose the password for signing in, on this Mac and on your phone (12 characters or more)."
  read -rsp "Password: " first; echo
  [ "${#first}" -ge 12 ] || fail "that's shorter than 12 characters; nothing was changed"
  [ "$(printf %s "$first" | wc -c)" -le 72 ] || fail "that's longer than 72 bytes; nothing was changed"
  read -rsp "Again: " second; echo
  [ "$first" = "$second" ] || fail "the two don't match; nothing was changed"
  hash="$(printf %s "$first" | htpasswd -niBC 10 owner 2>/dev/null | head -1 | cut -d: -f2)"   # not on a command line
  case "$hash" in '$2y$10$'*) ;; *) fail "couldn't make the password's hash" ;; esac
  setting EIP_OWNER_PASSWORD_HASH "{bcrypt}$hash"
}

stop() {
  launchctl bootout "$SERVICE" 2>/dev/null || true
  for _ in $(seq 40); do launchctl print "$SERVICE" >/dev/null 2>&1 || return 0; sleep 0.5; done
  fail "the running copy didn't stop"
}

start() { launchctl bootstrap "gui/$(id -u)" "$PLIST"; }

# While app.previous.jar exists, app.jar hasn't answered yet, and the previous one is the one that works.
restore() { [ ! -f "$APP/app.previous.jar" ] || mv -f "$APP/app.previous.jar" "$APP/app.jar"; }

go_back() {
  (stop)
  if [ "$UPDATING" = first ]; then
    rm -f "$APP/app.jar" "$PLIST"
    echo "!! nothing is running now" >&2
    return
  fi
  restore
  start
  if answers; then
    echo "!! went back to the version before, which is running" >&2
  else
    echo "!! the version before doesn't answer either. See $LOGS/eip.log" >&2
  fi
}

# Up, and with the pages that are inside app.jar: not an older copy, nor another program on the port.
answers() {
  local pages
  pages="$(unzip -p "$APP/app.jar" BOOT-INF/classes/static/sw.js 2>/dev/null)" || return 1
  for _ in $(seq "${EIP_WAIT:-90}"); do
    if [ "$(curl -s -m 2 -o /dev/null -w '%{http_code}' "http://127.0.0.1:$PORT/api/auth/me")" = 200 ]; then
      [ "$(curl -s -m 2 "http://127.0.0.1:$PORT/sw.js")" = "$pages" ] && return 0
    fi
    sleep 1
  done
  return 1
}

# The jar to install: main as it is on GitHub, built in a temporary folder.
build() {
  BUILD="$(mktemp -d)"
  git -C "$ROOT" fetch -q origin main || echo "   (GitHub can't be reached: using main as last fetched)"
  echo "==> building $(git -C "$ROOT" log -1 --format='%h, %cd' --date=short "$REF")"
  git -C "$ROOT" archive "$REF" backend frontend | tar -x -C "$BUILD"
  (cd "$BUILD/frontend" && npm ci --silent --no-audit --no-fund && npm run -s build:home -- --logLevel error)
  mkdir -p "$BUILD/backend/src/main/resources/static"
  cp -R "$BUILD/frontend/dist-home/." "$BUILD/backend/src/main/resources/static/"
  (cd "$BUILD/backend" && ./mvnw -q -DskipTests package)
  JAR="$(ls "$BUILD"/backend/target/eip-*.jar)"
}

write_files() {
  mkdir -p "$HOME/Library/LaunchAgents" "$LOGS"
  put "$APP/run.sh" <<'RUN'
#!/bin/bash
# Started by macOS at login. Written by deploy/mac/install.sh.
umask 077
cd "$(dirname "$0")" || exit 1
set -a; . ./settings.env; set +a
JAVA_HOME="$(/usr/libexec/java_home -v 21+)" || exit 1
export SPRING_PROFILES_ACTIVE="home${OPENAI_API_KEY:+,live}"
export LOGGING_FILE_NAME="$HOME/Library/Logs/eip.log"
exec "$JAVA_HOME/bin/java" -Xmx400m -jar app.jar
RUN
  put "$PLIST" <<PLIST_END
<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
  <key>Label</key><string>$LABEL</string>
  <key>ProgramArguments</key>
  <array><string>/bin/bash</string><string>$(xml "$APP/run.sh")</string></array>
  <key>EnvironmentVariables</key>
  <dict><key>HOME</key><string>$(xml "$HOME")</string></dict>
  <key>RunAtLoad</key><true/>
  <key>KeepAlive</key><true/>
  <key>ThrottleInterval</key><integer>10</integer>
  <key>ProcessType</key><string>Interactive</string>
  <key>StandardOutPath</key><string>/dev/null</string>
  <key>StandardErrorPath</key><string>$(xml "$LOGS/eip-start.log")</string>
</dict>
</plist>
PLIST_END
  plutil -lint -s "$PLIST"
}

case "${1:-}" in
  remove)
    stop
    rm -f "$PLIST" "$APP"/app.jar "$APP"/app.previous.jar "$APP"/run.sh "$SETTINGS" "$LOGS"/eip.log* "$LOGS/eip-start.log"
    rmdir "$APP" 2>/dev/null || true
    echo "removed. Your expenses are still in the database."
    exit 0 ;;
  password)
    [ -f "$SETTINGS" ] || fail "it isn't installed yet: run ./deploy/mac/install.sh first"
    ask_password
    stop; start
    answers || fail "it doesn't answer. See $LOGS/eip.log"
    echo "done. Every device has to sign in again."
    exit 0 ;;
  "") ;;
  *) fail "use it without anything, or with: password, remove" ;;
esac

# --- install or update -------------------------------------------------------------------------
/usr/libexec/java_home -v 21+ >/dev/null 2>&1 || fail "Java 21 or newer is needed"
mkdir -p "$APP"
grep -qs "^EIP_OWNER_PASSWORD_HASH=" "$SETTINGS" || ask_password
grep -qs "^EIP_REMEMBER_KEY=" "$SETTINGS" || setting EIP_REMEMBER_KEY "$(openssl rand -hex 32)"
setting EIP_HOME_PORT "$PORT"
[ -z "${EIP_TRY_DB:-}" ] || setting EIP_DB_NAME "$EIP_TRY_DB"   # not EIP_DB_NAME: it may be left over from development
if [ -n "${OPENAI_API_KEY:-}" ]; then
  setting OPENAI_API_KEY "$OPENAI_API_KEY"
elif ! grep -qs "^OPENAI_API_KEY=" "$SETTINGS"; then
  echo "   (no OPENAI_API_KEY in this Terminal: suggestions come from your history and rules only)"
fi

if [ -n "${EIP_JAR:-}" ]; then JAR="$EIP_JAR"; else build; fi
[ -n "${EIP_TRY_DB:-}" ] || "$ROOT/db/backup.sh"      # a new version may change the database

echo "==> installing"
restore                           # an update that was cut short, by a power loss for example
cp "$JAR" "$APP/app.new.jar"      # what can run out of space comes first, while the app still runs
write_files
if [ -f "$APP/app.jar" ]; then UPDATING=update; else UPDATING=first; fi
stop
! curl -s -m 2 -o /dev/null "http://127.0.0.1:$PORT/" || fail "another program is using port $PORT"
[ "$UPDATING" = first ] || mv "$APP/app.jar" "$APP/app.previous.jar"
mv "$APP/app.new.jar" "$APP/app.jar"
start
if answers; then
  UPDATING=""
  rm -f "$APP/app.previous.jar"
  echo "done: it's running on this Mac, and starts by itself when you log in."
  exit 0
fi
echo "!! the new version doesn't answer. The end of its log ($LOGS/eip.log):" >&2
grep -hE "ERROR|Caused by|Description:|Action:" "$LOGS/eip.log" 2>/dev/null | tail -5 >&2 || true
exit 1
