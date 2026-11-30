# Phase 6 — Auth + Public Demo Deployment

_The recorded pre-deploy gate ("add authn/authz before exposing writes") made real, plus the deployment it gates. Runs after Phase 5, or before it if job-search timing demands._

---

## Objective

Put a **demo instance** of the app on a public URL a recruiter can open, protected by authentication and running **synthetic data only** — while the real instance (real data) stays local/Tailscale, untouched. Plus the minimum production hygiene: HTTPS, secrets, backups, CI.

## The core design decision: two instances, two datasets

**The real 17-month dataset never deploys.** It's real financial data; the repo has protected it since commit #1, and a public demo must not undo that.

| | Real instance | Demo instance |
|---|---|---|
| Where | Local + Tailscale | VPS, public URL |
| Data | Real (17+ months) | Synthetic `examples/` dataset |
| Auth | Optional (network-isolated) | Required |
| LLM key | Personal key | Same key, **rate-limited hard** |

**Demo dataset task (part of this phase):** the single synthetic `examples/` month isn't enough — trend, averages, and drift need history. Generate ~12 synthetic months (script it: plausible per-category distributions, a couple of spiky one-offs so the spiky/sparse badges show, a partial current month so run-rate demos). Loaded via the same loader → the demo exercises the *real* pipeline, which is itself part of the portfolio story. Mark the demo UI clearly ("Demo data — synthetic").

## Part 1 — Authentication (Spring Security)

Scope it to what a single-user app + demo actually needs — no user tables, no registration, no OAuth provider integration:

- **Spring Security, session-based form login.** One user, credentials from env (`APP_USER`, `APP_PASSWORD` bcrypt hash). Sessions over JWT: one server, browser client — JWT adds complexity and token-invalidation problems for zero benefit here. (Know why for interviews: stateless tokens earn their cost at horizontal scale, which this isn't.)
- **CSRF enabled** (cookie-to-header, Vite client sends the token) — you have browser-session write endpoints; disabling CSRF would be wrong, and handling it properly is portfolio-relevant.
- All `/api/**` authenticated; login page + static assets public. Actuator (if present) locked down or removed.
- **Read-only demo role (recommended):** demo visitor account = read + `/api/query`, writes forbidden (403). Recruiters explore; nobody vandalizes the demo between your resets. Your account keeps write. Two in-memory users, one `hasRole` split — cheap.
- **Rate-limit `/api/query` per session** (e.g. 10/min, Bucket4j or a simple filter): it's the endpoint that spends OpenAI money — an unthrottled public LLM endpoint is a wallet attack surface.
- Local dev unchanged: `security.enabled=false` style toggle or a permissive dev profile, so daily use doesn't grow a login step.

## Part 2 — Deployment (VPS, compose-first)

- **Hetzner/DO smallest tier (~₹400–600/mo).** Deploy the existing docker-compose with a prod profile: backend (Flyway migrates on boot — the coherence script has kept this deployable), Postgres (named volume), frontend static build.
- **Caddy** as reverse proxy — HTTPS via Let's Encrypt automatically, ~5-line config. (nginx works; Caddy removes the cert toil.)
- Secrets via `.env` on the server (never in repo): DB password, `OPENAI_API_KEY`, `APP_PASSWORD` hash. Set a **hard monthly spend cap on the OpenAI key** as the backstop behind the rate limit.
- Frontend: Vite production build served by Caddy; API same-origin behind the proxy → **the CORS dev config doesn't apply in prod** (verify, given the project's CORS history).
- **Backups:** nightly `pg_dump` cron to a dated file + copy off the box (even object storage free tier). Demo data is regenerable, but backup discipline is part of the story being told.
- Demo reset: a script/cron to reload the synthetic dataset weekly (loader `--replace` semantics already exist).

## Part 3 — CI (GitHub Actions — pairs with the repo going pushed/portfolio-ready)

- On push/PR: build + full backend suite (Testcontainers runs fine on GH runners) + frontend tests. Eval stays manual (live key, nondeterministic — not CI's job).
- Deploy job (manual trigger is fine v1): build images or rsync + `docker compose up -d` over SSH.
- This is also the moment the repo needs its **public-readiness pass**: README (architecture diagram, the AI-arc story, demo URL + demo credentials), license, secrets-scan of history (should be clean given `.gitignore`-before-init — verify anyway with a scanner before flipping public or sharing).

## Testing

- Security: MockMvc — unauthenticated `/api/**` → 401; demo role write → 403; CSRF-missing write → 403; login flow.
- Rate limit: unit/IT for the bucket (11th request in a minute → 429).
- Smoke script against the deployed URL: login, one read, one NL query, TLS valid.
- The golden set run once against the deployed demo (synthetic numbers — build 3–4 demo-data golden cases rather than porting the real-data ones).

## Acceptance

- [ ] Public URL, HTTPS, login required; demo account is read+query only; writes 403 for demo, 200 for owner.
- [ ] Demo runs ≥12 synthetic months; all views (incl. averages badges, run-rate, Ask tab) demo meaningfully; "synthetic data" marked in UI.
- [ ] Real data verifiably absent from server and repo (no real CSVs, no real DB dump; secrets scan clean).
- [ ] `/api/query` rate-limited + OpenAI spend cap set.
- [ ] Nightly backup cron proven (restore once).
- [ ] CI green on push; deploy path documented in README.
- [ ] Local dev workflow unchanged (no login friction).

## Deliberately out

- Multi-user registration/OAuth — that's the SaaS track (with the bulk-import backlog item), not the portfolio track.
- Kubernetes/managed-DB migration — compose on one VPS is the right size and the better learning story at this scale.
- Custom domain — optional polish (~₹1k/yr), not gating.
