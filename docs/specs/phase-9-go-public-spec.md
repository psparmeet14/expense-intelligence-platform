# Phase 9 — Go public: working demo, data out of the code, fresh public repo

## Objective

Make the project linkable from a resume: a public GitHub repo with **no real
financial data in it**, and a live demo a recruiter can open in one click where
every feature — including the AI ones — works.

Three things block that today:

1. **The demo's AI is broken.** OpenAI retired `gpt-4.1-nano`, the model behind
   suggest/enrich/split/audit; a provider error on `/api/query` surfaces as a bare 500.
2. **Real data is committed.** The correction lists under `data/`, the NL-query
   golden set (expected answers are real monthly totals), a few docs that quote real
   figures, and the budget seed.
3. **Visitors need a password** that is "shared on request".

## Part A — AI back up, and resilient to the next retirement

- Chat model for suggest/enrich/split/audit → **`gpt-5.4-nano`** (the model the
  July calibration audit already validated: same accuracy, far better calibrated
  confidence). Ask/Advisor narration (`eip.query.model`) stays **`gpt-4.1-mini`**
  unless the golden eval passes on **`gpt-5.4-mini`** — swap only on evidence.
- Both become env-overridable (`EIP_CHAT_MODEL`, `EIP_QUERY_MODEL`) so a future
  retirement is a `.env` edit + restart on the server, not a rebuild.
- Provider failures (`NonTransientAiException` — retired model, exhausted credits,
  bad key — and `TransientAiException` after retries) map to **503 ProblemDetail**
  with a human message ("The AI service is unavailable right now"), never a 500.
  The UI already renders ProblemDetail `detail`.

## Part B — "Try the demo" (no password)

- `POST /api/auth/demo` (permitAll, CSRF-protected like login) signs the visitor in
  as the read-only demo account. Same session hygiene as form login: session id
  rotated (fixation), CSRF token rotated, context saved to the session.
- Gated by `eip.security.demo-login` (`EIP_DEMO_LOGIN`, default **false**) — 404 when
  off, so a private owner-only instance never exposes it. The demo compose turns it on.
- `GET /api/auth/me` (anonymous) reports `demoLogin: true|false`; the login page shows
  the button only when the server offers it. The owner form stays below it.
- Risk accepted: identical to publishing the demo password. Writes stay 403 for the
  demo role; `/api/query` keeps its per-session rate limit; the demo OpenAI project
  keeps its hard spend cap.

## Part C — Data out of the code repo

- `data/` becomes its **own private git repo** (correction lists + the real golden
  set), so corrections stay versioned and backed up without ever touching the public
  repo. Raw sheets and tidy CSVs stay local-only (the source of truth is the Drive sheet).
- The public repo ignores `/data/` entirely — no exceptions.
- Pipeline scripts are unchanged: they still read `data/*.txt` from the same paths.

## Part D — Scrub

- **Golden set → synthetic.** `golden-queries.json` is regenerated against the demo
  dataset, with expected figures read from the app's own aggregation endpoints on a
  DB loaded with only `examples/demo`. Anyone who clones can run the eval. The eval
  test reads `EIP_GOLDEN_QUERIES` (a file path) when set — the real-data set lives
  in the private data repo.
- **Budget defaults → made-up round numbers.** The seed is `ON CONFLICT DO NOTHING`,
  so existing databases keep their own budgets; only a fresh DB gets the defaults.
  The demo generator's budget map mirrors the seed.
- **Demo dataset regenerated** with the new budgets, ending at the current month
  (Nov 2026) instead of July, so the demo doesn't look abandoned.
- **Docs:** point-in-time notes (`HANDOFF.md`, `docs/STATUS-*`) are dropped; specs
  that quote real figures are generalized.

## Part E — Ship hardening + demo reload

- `ship.sh` image transfer: save to a file → resumable `rsync --partial` →
  `systemd-run` load on the droplet (the streaming pipe stalls on the ~450 KB/s link).
- Demo reload (one-time): backup → clear demo transactions → load regenerated
  months → enrich + split (demo key) → trim review queue to 10 → seed profile +
  demo budgets → re-snapshot baseline (the weekly reset restores it).

## Part F — Publish

- **Verification gate before anything goes public:** every distinct real
  description, every non-round real amount, every real month×category total, and
  every name in the correction lists is searched for across the exact tree being
  published. Publish only at zero unexplained hits.
- Fresh repo, single initial commit; the old history stays in the renamed private
  repo. README: one-click demo, "developed privately Jul–Nov 2026, phase specs in
  `docs/specs`", how to run the eval on synthetic data.
- CI green on the public repo before the link goes on the resume.

## Acceptance

- Demo: "Try the demo" → dashboard; Ask answers a question; Advisor renders; writes 403.
- `./mvnw test` and `npm test` green; CI green on the public repo.
- Verification scan: zero real-data hits in the published tree.
- Both resume links resolve: the GitHub repo and the demo.

## Deliberately out

- **Rolling demo.** The demo still freezes at its generation month; a monthly
  regenerate-and-reload job would keep "this month" current. Later.
- Hosting the owner's real data, Drive sync, budgets UI, multi-user, email ingestion
  (steps 2+).
