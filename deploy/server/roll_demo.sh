#!/usr/bin/env bash
# Daily demo roll (Phase 13.2): restore the enriched pool (demo-baseline.sql), keep the 12
# full months before this one plus this month up to yesterday, re-seed the profile and trim
# the review queue. No LLM calls, no Python; about a minute, the app's restart included.
# Replaces the weekly reset — it also wipes anything visitors or the owner did. Cron: runbook.
#   /opt/eip/bin/roll_demo.sh
set -euo pipefail
cd /opt/eip
test -f demo-baseline.sql || { echo "no /opt/eip/demo-baseline.sql — build the pool first (runbook)"; exit 1; }

COMPOSE="docker compose -f docker-compose.prod.yml"
$COMPOSE stop app >/dev/null
# Whatever fails below, don't leave the demo down: start the app on the database as it is.
trap 'echo "roll failed — starting the app anyway (runbook: The demo pool)"; $COMPOSE start app >/dev/null' ERR
$COMPOSE exec -T db psql -q -U postgres -d postgres \
  -c "DROP DATABASE IF EXISTS eip WITH (FORCE);" -c "CREATE DATABASE eip;"
$COMPOSE exec -T db psql -q -U postgres -d eip < demo-baseline.sql

# The window, by the database's date (UTC, the same clock as the app): today's rows and later
# go, and so does everything before the first of the month twelve months back. Line items
# follow their transaction (ON DELETE CASCADE).
$COMPOSE exec -T db psql -q -U postgres -d eip -v ON_ERROR_STOP=1 -c "
  DELETE FROM transactions
   WHERE txn_date >= CURRENT_DATE
      OR txn_date < (date_trunc('month', CURRENT_DATE) - interval '12 months')::date;"

/opt/eip/bin/seed_profile.sh >/dev/null    # salary from the window's first month
/opt/eip/bin/trim_review.sh 10 >/dev/null  # the 10 latest pending rows stay to review
$COMPOSE start app >/dev/null
$COMPOSE exec -T db psql -U postgres -d eip -tAc \
  "select 'demo rolled: ' || min(txn_date) || ' to ' || max(txn_date) || ', ' || count(*) || ' rows' from transactions;"
