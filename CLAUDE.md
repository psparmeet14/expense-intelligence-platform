# CLAUDE.md

Personal-finance app: Spring Boot 3.5 / Java 21 API (`backend/`), React 18 + Vite dashboard
(`frontend/`), Postgres 16 with Flyway migrations. **This repo is public.**

## Commands

- **Database:** run `docker compose up -d` (Postgres on :5433).
- **API:** `cd backend && ./mvnw spring-boot:run` (:8080).
  - The AI features need `-Dspring-boot.run.profiles=live` with `OPENAI_API_KEY` in the environment.
  - To stop it, kill by port: `kill $(lsof -ti tcp:8080)`. A pattern match misses the forked JVM.
- **Dashboard:** `cd frontend && npm run dev` (:5173).
- **Backend tests:** run in a scratch copy with a clean build:
  `rsync -a --delete --exclude target backend/ <scratch>/ && cd <scratch> && ./mvnw -q clean test`.
  - A copy without `clean` can run stale classes: rsync keeps old mtimes, so Maven says "Nothing to compile".
  - Integration tests use Testcontainers, so Docker must be running.
- **Frontend tests and build:** `cd frontend && npm test && npm run build`.

## Conventions

- **The server computes; the client only formats.** Business math lives in services. React shows
  the numbers it gets and doesn't re-derive them.
- **Settings are date-versioned rows** (budgets, salary): a change applies from the current
  month, and past months keep their values.
- **Frontend style:** inline styles, and no new dependencies without a reason.
- **One definition per figure.** Savings rate = (salary − spent) ÷ salary, with investments
  counted as kept. "Typical month" = per-category median of the last 6 complete months
  (`TypicalSpend`). Current-month figures are measured to the last entry when data is behind
  (`Freshness`).
- **Plain language on screen.** No internal terms such as "projected", "partial", "caps" or
  "median"; `plainLanguage.test.jsx` guards the Overview.
- **Work flow:** `docs/specs/phase-*/` holds intent → spec → plan, each approved before the next.
  Bug fixes start with a failing test committed before the fix. Changes reach `main` by pull request.

## Guardrails

- **Never commit real financial data.** That covers transactions, amounts, salary, merchants
  and personal notes. Tests, fixtures and docs use invented numbers. Real data lives only in
  the private `data/` repo, which is git-ignored here.
- **Scan before every push, branches included** (pushed branches are public too). Run
  `backfill/.venv/bin/python -I data/tools/real_data_scan.py . <file-list>`. The second
  argument is a file containing paths, one per line. Also grep the changed files for the
  owner's salary figures, which the scanner doesn't know.
- **Never ask for or handle API keys in chat.** Keys live in the server's `.env`, entered over
  SSH by the owner.
- **Demo:** read-only role, with its own budget-capped AI key. It's updated only when the
  owner asks.

## Known traps

- **CORS:** a new HTTP method on an endpoint must also be added to `CorsConfig`, or the
  browser's preflight fails. Tests that skip CORS won't notice, so check in a real browser.
- **Node 26 test setup:** Node's built-in `localStorage` shadows jsdom's in vitest, and
  `src/test-setup.js` supplies a working one.
- **Testing locale formats:** Node's `en-IN` date and number formats differ from browsers. Use
  the hand-built formatters in `lib/format.js`.
- **Mockito:** don't create mocks inside another stubbing. Use plain records for projection rows.
