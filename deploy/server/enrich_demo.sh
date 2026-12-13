#!/usr/bin/env bash
# One-off enrichment of the demo rows so the demo shows realistic subcategories,
# statuses, review queues, and line-item splits. Costs a few hundred nano calls on
# the $2-capped demo key. Run once per pool build, after load_demo.sh and before
# snapshot_baseline.sh — the daily roll restores the snapshot, so this never runs on a schedule.
#   /opt/eip/bin/enrich_demo.sh
set -euo pipefail
cd /opt/eip

run_batch() {
  docker compose -f docker-compose.prod.yml run --rm --no-deps \
    -e SPRING_PROFILES_ACTIVE="$1" \
    -e CATEGORIZATION_CONFIDENCE_HIGH=0.80 \
    app
}

echo "==> enrich batch (merchant/subcategory, rule -> LLM)"
run_batch enrich
echo "==> split batch (line items, exact-sum gate)"
run_batch split
echo "done — check the Review tab, then run snapshot_baseline.sh"
