# Demo deployment runbook (Phase 6 Part 2)

One DigitalOcean droplet (1 GB, BLR1) runs the public demo: Caddy (TLS + static
frontend + `/api` proxy) → Spring Boot (`live,secure` profiles) → Postgres 16 with
**synthetic data only**. The real dataset never leaves the local machine.

## Layout on the droplet (`/opt/eip`)

```
/opt/eip/
  .env                    # secrets — filled BY HAND on the server, never in git
  docker-compose.prod.yml
  caddy/Caddyfile         # $SITE_ADDRESS from .env
  frontend/               # built SPA (rsync'd by ship.sh)
  data/tidy/ + load.py    # synthetic dataset + loader
  bin/                    # server scripts (load_demo, enrich_demo, snapshot, roll_demo, backup)
  demo-baseline.sql       # the enriched pool; the daily roll restores this
  backups/                # nightly pg_dumps (14 kept)
```

## First deploy

1. **Hostname**: create a free DuckDNS subdomain pointing at the droplet IP
   (duckdns.org → sign in → add domain → set IP). Or use a real domain later.
2. **Secrets** (on the server): `cp` the shipped `.env.example` to `/opt/eip/.env`
   and fill: `SITE_ADDRESS`, `POSTGRES_PASSWORD`, the **$2-capped demo**
   `OPENAI_API_KEY`, and the two bcrypt hashes
   (`htpasswd -bnBC 10 '' 'the-password' | tr -d ':\n'`, prefixed `{bcrypt}`).
   **Escape every `$` in a hash as `$$`** — compose interpolates `.env`, and an
   unescaped hash is silently truncated (every login fails, no error).
3. **Ship + start** (from the laptop, repo root): put the target in `deploy/.host`
   (`root@<droplet-ip>`, gitignored) or export `DEPLOY_HOST`, then `./deploy/ship.sh`
   — builds jar + amd64 image + frontend (`VITE_API_BASE=''`), regenerates the
   synthetic dataset, rsyncs everything, `compose up -d`. The image goes over as a
   file with resumable `rsync --partial` and is loaded under `systemd-run`, so a
   dropped connection means re-running the script, not starting over.
4. **Data: build the pool** (on the server, in order; see *The demo pool* below):
   `bin/load_demo.sh --fresh` → `bin/enrich_demo.sh` (one-off LLM pass so
   subcategories, review queues and splits demo well) → `bin/seed_profile.sh`
   (synthetic age, savings target and salary, the default budgets, monthly
   commitments, and the Phone and Festivals & gifts set-asides) →
   `bin/snapshot_baseline.sh` → `bin/roll_demo.sh` (cuts today's window).
   No `trim_review.sh` before the snapshot: the roll trims each day, keeping
   the latest pending rows.
5. **Cron** (root):
   ```
   17 2 * * *   /opt/eip/bin/backup.sh    >> /var/log/eip-backup.log 2>&1
   5  0 * * *   /opt/eip/bin/roll_demo.sh >> /var/log/eip-roll.log   2>&1
   ```
6. **Smoke test** (from anywhere):
   `BASE_URL=https://<site> DEMO_PASSWORD=... ./deploy/smoke.sh`

## Updating the demo

`./deploy/ship.sh` again — image + frontend + scripts are replaced, the DB volume
persists. If migrations changed, the app applies them on boot (Flyway), and again
after each day's roll restores the pool. The pool only needs rebuilding (step 4)
when `POOL_END` in `ship.sh` moves.

## The demo pool (Phase 13.2)

The demo always looks current: `ship.sh` generates full synthetic months from
Dec 2025 to `POOL_END` (Dec 2027), enriched once into `demo-baseline.sql`.
Each day at 00:05 UTC (the app's clock; 05:35 IST) `roll_demo.sh` restores that
pool, deletes today's and later rows and everything before the first of the month
twelve months back, re-seeds the profile (the salary starts at the window) and
keeps the 10 latest rows to review. Home shows last month's wrap-up until the 7th and the
weekly check-in after that, because visitors can't mark one done. No LLM calls; the demo is down for about a
minute while the app restarts.

- **Never snapshot after a roll** — the baseline must stay the whole pool.
- **A ship that adds a migration** (13.3 adds V7, 13.4 adds V8 to V10) needs the pool migrated before the
  next roll: the roll restores the snapshot, and `seed_profile.sh` needs the new schema
  (if it fails, the roll starts the app anyway, unseeded). Right after `ship.sh`:
  ```
  cd /opt/eip && C="docker compose -f docker-compose.prod.yml"
  $C stop app
  $C exec -T db psql -q -U postgres -d postgres -c "DROP DATABASE IF EXISTS eip WITH (FORCE);" -c "CREATE DATABASE eip;"
  $C exec -T db psql -q -U postgres -d eip < demo-baseline.sql
  $C start app   # Flyway migrates the whole pool; wait for "Started" in `$C logs app`
  bin/seed_profile.sh && bin/snapshot_baseline.sh && bin/roll_demo.sh
  ```
  This is the one snapshot not taken in a pool build, and it's safe: nothing was cut yet.
- **Before Dec 2027** bump `POOL_END`/`POOL_MONTHS` in `ship.sh`, ship, and
  rebuild the pool (step 4). The first 12 pool months are byte-identical to the
  tracked `examples/demo`.

## Notes

- db/app publish no host ports; only Caddy (80/443) is internet-facing. ufw allows
  22/80/443; fail2ban is active.
- The daily roll restores `demo-baseline.sql` — no LLM spend on rolls.
- JVM heap is capped (`backend/Dockerfile`) for the 1 GB box; 2 G swap is configured.
- Never copy real CSVs, real DB dumps, or the personal OpenAI key to this box.
