#!/usr/bin/env bash
# Nightly pg_dump of the demo DB. Demo data is regenerable — this is backup
# discipline (and covers demo-entered rows between resets). Keeps 14. Cron: see runbook.
set -euo pipefail
cd /opt/eip
mkdir -p backups
OUT="backups/eip-$(date +%Y%m%d-%H%M%S).sql"
docker compose -f docker-compose.prod.yml exec -T db pg_dump -U postgres -d eip > "$OUT"
ls -1t backups/eip-*.sql | tail -n +15 | xargs -r rm -f
echo "backup: $OUT ($(du -h "$OUT" | cut -f1))"
