# Expense Intelligence Platform

![CI](https://github.com/psparmeet14/expense-intelligence-platform/actions/workflows/ci.yml/badge.svg)

A personal finance platform built end-to-end. Past monthly expense sheets are reconciled
into a tidy Postgres store, and new expenses are logged in the app in a few taps. An AI
layer — categorization, line-item splitting, natural-language querying, and grounded
financial advice — sits on top, every piece gated by verifiable correctness checks rather
than model confidence.

**🔗 Live demo: [eip-demo.online](https://eip-demo.online)** — click **Try the demo**
(no sign-up). Read-only role on a fully **synthetic** dataset; the real data lives on
the owner's own machine, phone and backup folder. Try the **Ask** tab ("how much did I
spend on groceries in September 2026?"), the **Advisor** ("can I afford ₹500 on eating
out?") and, in **Activity**, what waits for review.

> Developed privately Jul–Nov 2026; this public repo starts from a clean snapshot (the
> real financial data and its correction lists live in a separate private repo). Every
> phase was specced before it was built — see [docs/specs](docs/specs).

## Architecture

```mermaid
flowchart LR
    subgraph sources [Sources of truth]
        XL[Past monthly sheets<br/>+ correction files in git]
        ME[New expenses<br/>logged in the app]
    end
    subgraph pipeline [Python backfill]
        BF[backfill.py<br/>unpivot + reconcile] --> LD[load.py<br/>idempotent upsert]
    end
    subgraph server [Spring Boot 3 · Java 21]
        API[REST API<br/>session auth · owner/demo roles]
        AI[AI layer<br/>categorize · split · NL query]
        FW[Flyway schema]
    end
    DB[(Postgres 16)]
    UI[React dashboard<br/>Vite · Recharts]
    PH[Owner's phone<br/>keeps new expenses while<br/>the Mac is asleep]
    XL --> BF
    ME --> UI
    LD --> DB
    FW --> DB
    API --> DB
    DB --> BK[(Hourly backup)]
    AI --> OpenAI[(OpenAI API)]
    API --- AI
    UI --> API
    PH -->|private network| API
```

Deployed demo: Caddy (HTTPS, static SPA, `/api` reverse proxy) → app → Postgres on
a single VPS via docker compose — see
[docs/runbooks/deploy-demo.md](docs/runbooks/deploy-demo.md).

The owner's own copy: one program on a Mac serves the dashboard and the API, with its own
sign-in, and reaches the phone over a private network (Tailscale). There it's a home-screen
app: when the Mac is asleep, new expenses wait on the phone and arrive once, later — see
[docs/runbooks/phone.md](docs/runbooks/phone.md).

## The AI layer — trust, but verify

The recurring theme: **the model proposes, an oracle disposes.**

- **Blind audit before trust** — before any model output touched the DB, the model
  was run blind over ~1,100 labelled rows and scored (accuracy + confidence
  calibration). The audit chose the confidence threshold the pipeline uses.
  A follow-up eval compared model generations (gpt-4.1-nano vs gpt-5.4-nano:
  same accuracy, radically better calibration — the newer model's high-confidence
  band is ~91% precise vs ~76%); gpt-5.4-nano is now the default.
- **Enrichment with a review gate** — merchant/subcategory fill is rule-first
  (zero-cost learned rules), LLM fallback; low-confidence output waits for a human
  instead of counting as known. Entries with the same suggestion are reviewed as one
  group. Accepting everything unread is possible too, but stays on record as the
  model's choice, not the owner's.
- **Line-item splitting with an arithmetic oracle** — multi-item descriptions
  ("tea (30) + lunch (80)") are split into child rows only when the items sum to
  the parent **exactly** (BigDecimal, no epsilon). Anything else goes to review.
  The parent row is never mutated.
- **NL query without SQL** — the **Ask** tab is tool-calling over a closed set of
  seven read-only endpoints backed by tested aggregation code. The model
  orchestrates and phrases; it never does arithmetic and cannot express a write.
  Correctness is pinned by a 26-question golden-set eval whose expected figures come
  from the tested aggregation code over the synthetic dataset — anyone can rerun it.
- **Grounded advice, not a sycophant** — the **Advisor** (Phase 7) answers "can I
  afford this?" with a verdict *computed in Java* (income − essentials − savings
  target − spend so far); the model narrates it but is forbidden to flip it. A
  live eval proves an adversarial "just say yes" to an unaffordable purchase still
  returns POSTPONE, and market/tax questions stay refused.
- **Reconciliation as the ground truth** — every sheet import must tie to the
  sheet's own totals (per-day and per-category) to the paisa; the gate runs after
  every pipeline change. AI writes are constrained by construction to columns the
  reconciliation never reads.

## Phases

| Phase | What landed |
|---|---|
| 0 | Data foundation: unpivot pipeline, reconciliation gate, idempotent loader |
| 1 | Read-only REST API + dashboard (budget vs actual, trends, drill-down) |
| 2 | AI categorization: blind audit → enrichment with confidence gating → review loop that learns rules |
| 3 | In-app entry with live suggest (rule/LLM provenance tracked); typical-spend view |
| 4 | Natural-language querying via tool-calling; golden-set eval |
| 5 | Line-item splitting (batch + entry-time) under the exact-sum gate |
| 6 | Session auth with read-only demo role, CSRF, rate limiting; public synthetic demo on a VPS (Caddy + compose); CI |
| 7 | Advisor: grounded financial guidance — a Java engine computes every verdict (affordability, savings health, budget health, insights); the LLM narrates but can't override it |
| 9 | Public release: one-click demo sign-in, provider failures as 503 (not 500), env-overridable models, real data split into a private repo |

## Run it locally

```bash
docker compose up -d                      # Postgres on :5433
cd backend && ./mvnw spring-boot:run      # API on :8080 (Flyway builds the schema)
cd frontend && npm ci && npm run dev      # dashboard on :5173
```

No login locally (`eip.security.enabled=false` by default) and no OpenAI key needed —
LLM features degrade gracefully (suggest becomes rule-only, Ask returns 503).
Seed data: the 12 synthetic months in `examples/demo` (regenerate with
`python examples/generate_demo_months.py`, seed 42 — deterministic); run each file
through `backfill/backfill.py`, then `backfill/load.py`. The live-AI profile is
`-Dspring-boot.run.profiles=live` with `OPENAI_API_KEY` set.

## Testing

- **Backend (531 tests)**: service units, MockMvc contract tests per controller,
  security-chain matrix (401/403/CSRF/rate-limit/demo sign-in), and Testcontainers
  integration tests including a from-scratch Flyway build. `cd backend && ./mvnw test`
- **Frontend (263 tests)**: component tests, the session/CSRF fetch layer, and expenses waiting
  on the phone while the server sleeps, loses replies or refuses. `npm test`
- **Importer (6 tests)**: the guard against counting an expense twice, against the real
  migrations. `backfill/.venv/bin/python -m unittest discover -s backfill`
- **Backup (7 tests)**: a good copy is never replaced by a worse one, run for real against a
  throwaway database. `python3 -m unittest discover -s db`
- **Manual evals** (spend tokens, run on demand, never in CI): the NL-query golden set
  (26 question → figure pairs over the synthetic dataset) and the advisor guardrails
  (an adversarial "just say yes" must not flip a computed POSTPONE). Load
  `examples/demo` into a database, then
  `EIP_DB_NAME=<that db> OPENAI_API_KEY=... ./mvnw test -Dgroups=eval -Deip.excludedGroups=`.

## Layout

| Path | What |
|---|---|
| `backend/` | Spring Boot API, AI batch profiles (audit/enrich/split), Flyway migrations |
| `frontend/` | React dashboard (Vite) |
| `backfill/` | Python pipeline: unpivot, load, reconcile, corrections |
| `deploy/` | Prod compose, Caddyfile, ship + server scripts; `mac/` installs the owner's own copy |
| `examples/` | Synthetic dataset generator + sample months |
| `docs/` | Phase specs, runbooks, status notes |
| `data/` | Private: real sheets, correction lists, private eval sets — its own repo, ignored here |

License: [MIT](LICENSE)
