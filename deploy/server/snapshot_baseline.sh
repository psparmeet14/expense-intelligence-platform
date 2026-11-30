#!/usr/bin/env bash
# Freeze the current demo DB as the reset baseline. Run once after
# load_demo.sh + enrich_demo.sh have produced the state you want visitors to see.
#   /opt/eip/bin/snapshot_baseline.sh
set -euo pipefail
cd /opt/eip

docker compose -f docker-compose.prod.yml exec -T db pg_dump -U postgres -d eip > demo-baseline.sql
echo "baseline: /opt/eip/demo-baseline.sql ($(du -h demo-baseline.sql | cut -f1))"
