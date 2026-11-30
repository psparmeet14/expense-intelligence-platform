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
  bin/                    # server scripts (load_demo, enrich_demo, snapshot, reset, backup)
  demo-baseline.sql       # frozen post-enrich state; reset restores this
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
4. **Data** (on the server, in order):
   `bin/load_demo.sh` (`--fresh` when the generated month window moved) →
   `bin/enrich_demo.sh` (one-off LLM pass so subcategories,
   review queues, and splits demo well) → `bin/trim_review.sh 10` (keep only a
   few pending-review rows) → `bin/seed_profile.sh` (synthetic income/age so the
   Advisor tab has numbers, and the default budgets) → `bin/snapshot_baseline.sh`.

   **Advisor-only update (Phase 7, no data rebuild):** deploying the new image
   applies the additive V5 migration to the existing demo DB on boot (adds
   `user_profile` + `category_nature`, seeds the nature taxonomy + an empty
   profile) — no reload/enrich needed. Just: `./deploy/ship.sh` →
   `bin/seed_profile.sh` → `bin/snapshot_baseline.sh` (re-freeze so the weekly
   reset keeps the advisor tables + profile).
5. **Cron** (root):
   ```
   17 2 * * *   /opt/eip/bin/backup.sh    >> /var/log/eip-backup.log 2>&1
   0  5 * * MON /opt/eip/bin/reset_demo.sh >> /var/log/eip-reset.log  2>&1
   ```
6. **Smoke test** (from anywhere):
   `BASE_URL=https://<site> DEMO_PASSWORD=... ./deploy/smoke.sh`

## Updating the demo

`./deploy/ship.sh` again — image + frontend + scripts are replaced, the DB volume
persists. If migrations changed, the app applies them on boot (Flyway).

## Notes

- db/app publish no host ports; only Caddy (80/443) is internet-facing. ufw allows
  22/80/443; fail2ban is active.
- The weekly reset restores `demo-baseline.sql` — no LLM spend on resets.
- JVM heap is capped (`backend/Dockerfile`) for the 1 GB box; 2 G swap is configured.
- Never copy real CSVs, real DB dumps, or the personal OpenAI key to this box.
