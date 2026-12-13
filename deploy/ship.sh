#!/usr/bin/env bash
# Build everything LOCALLY and ship to the demo droplet (no registry, no server-side
# builds — the 1 GB box can't compile). Run from the repo root:
#   ./deploy/ship.sh                       # full: jar + image + frontend + files + up
#   DEPLOY_HOST=root@1.2.3.4 ./deploy/ship.sh
# The host comes from DEPLOY_HOST, else from deploy/.host (one line, gitignored — the
# droplet address stays out of the public repo).
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
HOST="${DEPLOY_HOST:-$(cat deploy/.host 2>/dev/null || true)}"
[ -n "$HOST" ] || { echo "!! set DEPLOY_HOST=root@<droplet-ip> or write it to deploy/.host"; exit 1; }

echo "==> 1/6 backend jar (tests skipped — run the suite before shipping)"
(cd backend && ./mvnw -q -DskipTests package)

echo "==> 2/6 backend image (linux/amd64)"
docker buildx build --platform linux/amd64 -t eip-backend:latest backend/ --load

echo "==> 3/6 frontend prod build (same-origin API + synthetic-data badge)"
(cd frontend && VITE_API_BASE='' VITE_DEMO_BADGE=1 npm run build)

# The demo's pool (Phase 13.2): full months from Dec 2025 to POOL_END, enriched once on the
# server; the daily roll (bin/roll_demo.sh) shows the last 12 months up to yesterday. Bump
# POOL_END (and POOL_MONTHS) before it runs out, then rebuild the pool (runbook).
POOL_END=2027-12
POOL_MONTHS=25
echo "==> 4/6 demo dataset (synthetic pool to $POOL_END, generated fresh)"
TIDY_DIR="$(mktemp -d)"
backfill/.venv/bin/python examples/generate_demo_months.py --end "$POOL_END" --months "$POOL_MONTHS" \
  --partial-day 31 --out "$TIDY_DIR/raw" >/dev/null
for f in "$TIDY_DIR"/raw/*.csv; do
  backfill/.venv/bin/python backfill/backfill.py "$f" --out "$TIDY_DIR/tidy" >/dev/null \
    || { echo "reconciliation FAILED for $f"; exit 1; }
done
echo "    $(ls "$TIDY_DIR/tidy" | wc -l | tr -d ' ') tidy months generated + reconciled"

echo "==> 5/6 ship to $HOST"
# Image: save to a file, resumable rsync, then load under systemd-run on the droplet. The
# old streaming pipe (docker save | ssh docker load) stalled on the slow link and died with
# any SSH hiccup; a re-run of this script now resumes the transfer instead of restarting it.
IMG_DIR="$(mktemp -d)"
docker save eip-backend:latest | gzip -n > "$IMG_DIR/eip-backend.tar.gz"   # -n: stable bytes, so rsync deltas a retry
rsync -a --partial --timeout=120 -e "ssh -o ServerAliveInterval=30" \
  "$IMG_DIR/eip-backend.tar.gz" "$HOST":/opt/eip/eip-backend.tar.gz
rm -rf "$IMG_DIR"
ssh -o ServerAliveInterval=30 "$HOST" 'systemd-run --unit=eip-image-load --collect --wait --quiet \
  /bin/sh -c "gunzip -c /opt/eip/eip-backend.tar.gz | docker load && rm -f /opt/eip/eip-backend.tar.gz"'
rsync -az --delete frontend/dist/ "$HOST":/opt/eip/frontend/
rsync -az deploy/docker-compose.prod.yml "$HOST":/opt/eip/docker-compose.prod.yml
rsync -az deploy/caddy/Caddyfile "$HOST":/opt/eip/caddy/Caddyfile
rsync -az deploy/.env.example "$HOST":/opt/eip/.env.example
rsync -az deploy/server/ "$HOST":/opt/eip/bin/
rsync -az --delete "$TIDY_DIR/tidy/" "$HOST":/opt/eip/data/tidy/
rsync -az backfill/load.py "$HOST":/opt/eip/data/load.py
ssh "$HOST" 'chmod +x /opt/eip/bin/*.sh'
rm -rf "$TIDY_DIR"

echo "==> 6/6 (re)start the stack"
ssh "$HOST" 'test -f /opt/eip/.env || { echo "!! /opt/eip/.env missing — copy .env.example and fill it first"; exit 1; }
cd /opt/eip && docker compose -f docker-compose.prod.yml up -d && docker compose -f docker-compose.prod.yml ps'
echo "done."
