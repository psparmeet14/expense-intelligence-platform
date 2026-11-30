#!/usr/bin/env bash
# Keep only a handful of PENDING_REVIEW rows for the demo — a full 150+ queue
# isn't needed to show the review feature — and auto-confirm the rest. Runs after
# enrich_demo.sh, before snapshot_baseline.sh. Idempotent (re-running with the
# same N is a no-op once trimmed).
#   /opt/eip/bin/trim_review.sh [keep=10]
set -euo pipefail
cd /opt/eip
KEEP="${1:-10}"
COMPOSE="docker compose -f docker-compose.prod.yml"

$COMPOSE exec -T db psql -U postgres -d eip -c "
  UPDATE transactions SET categorization_status = 'AUTO_CONFIRMED', updated_at = now()
  WHERE categorization_status = 'PENDING_REVIEW'
    AND txn_id NOT IN (
      SELECT txn_id FROM transactions
      WHERE categorization_status = 'PENDING_REVIEW'
      ORDER BY txn_date DESC
      LIMIT ${KEEP});"

echo "kept up to ${KEEP} pending review row(s); status now:"
$COMPOSE exec -T db psql -U postgres -d eip -tAc \
  "select categorization_status, count(*) from transactions group by 1 order by 1;"
