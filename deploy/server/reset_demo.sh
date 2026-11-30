#!/usr/bin/env bash
# Weekly demo reset: restore the frozen baseline (no LLM spend, deterministic).
# Wipes anything visitors did and anything the owner demoed. Cron: see runbook.
#   /opt/eip/bin/reset_demo.sh
set -euo pipefail
cd /opt/eip
test -f demo-baseline.sql || { echo "no /opt/eip/demo-baseline.sql — run snapshot_baseline.sh first"; exit 1; }

COMPOSE="docker compose -f docker-compose.prod.yml"
$COMPOSE stop app >/dev/null
$COMPOSE exec -T db psql -q -U postgres -d postgres \
  -c "DROP DATABASE IF EXISTS eip WITH (FORCE);" -c "CREATE DATABASE eip;"
$COMPOSE exec -T db psql -q -U postgres -d eip < demo-baseline.sql
$COMPOSE start app >/dev/null
echo "demo reset to baseline at $(date -Is)"
