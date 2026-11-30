#!/usr/bin/env bash
# Load the synthetic tidy CSVs into the demo DB (idempotent — load.py upserts on
# raw_ref). Run on the droplet AFTER the app has booted once (Flyway owns the schema):
#   /opt/eip/bin/load_demo.sh            # upsert (same months, refreshed values)
#   /opt/eip/bin/load_demo.sh --fresh    # clear demo transactions first — use when the
#                                        # generated month window moved (Phase 9), or old
#                                        # months would linger next to the new ones
set -euo pipefail
cd /opt/eip
source .env

if [ "${1:-}" = "--fresh" ]; then
  # Demo DB only (synthetic data). Items first via the same statement — they FK the parent.
  docker compose -f docker-compose.prod.yml exec -T db psql -U postgres -d eip -v ON_ERROR_STOP=1 \
    -c "TRUNCATE transaction_items, transactions;"
  echo "cleared demo transactions for a fresh load"
fi

docker run --rm --network eip_default \
  -v /opt/eip/data:/work -w /work \
  -e EIP_DSN="host=db port=5432 dbname=eip user=postgres password=${POSTGRES_PASSWORD}" \
  python:3.12-slim \
  sh -c 'pip install -q "psycopg[binary]" >/dev/null && python load.py "tidy/*.csv"'
