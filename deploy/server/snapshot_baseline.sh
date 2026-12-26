#!/usr/bin/env bash
# Freeze the current demo DB as the baseline the daily roll restores — the whole enriched
# pool (Phase 13.2). Run only in a pool build, after load_demo.sh --fresh, enrich_demo.sh and
# seed_profile.sh. Never after a roll: that would save the cut-down window over the pool.
#   /opt/eip/bin/snapshot_baseline.sh
set -euo pipefail
cd /opt/eip

docker compose -f docker-compose.prod.yml exec -T db pg_dump -U postgres -d eip > demo-baseline.sql
echo "baseline: /opt/eip/demo-baseline.sql ($(du -h demo-baseline.sql | cut -f1))"
