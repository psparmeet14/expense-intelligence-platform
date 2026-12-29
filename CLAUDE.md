# CLAUDE.md

Personal-finance app: Spring Boot 3.5 / Java 21 API (`backend/`), React 18 + Vite dashboard
(`frontend/`), Postgres 16 with Flyway migrations. **This repo is public.**

## Commands

- **Database:** run `docker compose up -d` (Postgres on :5433).
- **API:** `cd backend && ./mvnw spring-boot:run` (:8080).
  - The AI features need `-Dspring-boot.run.profiles=live` with `OPENAI_API_KEY` in the environment.
  - To stop it, kill by port: `kill $(lsof -ti tcp:8080)`. A pattern match misses the forked JVM.
- **Dashboard:** `cd frontend && npm run dev` (:5173).
- **The owner's everyday copy** (:8090, `docs/runbooks/phone.md`): `./deploy/mac/install.sh` installs
  or updates it from GitHub's `main`, outside this folder. It runs all the time on the real
  database, with its own sign-in (`home` profile, `npm run build:home`).
- **Backend tests:** run in a scratch copy with a clean build:
  `rsync -a --delete --exclude target backend/ <scratch>/ && cd <scratch> && ./mvnw -q clean test`.
  - A copy without `clean` can run stale classes: rsync keeps old mtimes, so Maven says "Nothing to compile".
  - Integration tests use Testcontainers, so Docker must be running.
- **Frontend tests and build:** `cd frontend && npm test && npm run build`.
- **Importer tests:** `backfill/.venv/bin/python -m unittest discover -s backfill` (a throwaway
  database on the local Postgres).
- **Backup tests:** `python3 -m unittest discover -s db` (the same, in the Postgres container).
- **Backups:** `./db/backup.sh` before anything risky; `./db/restore-check.sh` proves the newest
  automatic copy restores. `db/install-backup.sh` sets the hourly one up on the owner's Mac.

## Conventions

- **The server computes; the client only formats.** Business math lives in services. React shows
  the numbers it gets and doesn't re-derive them.
- **Settings are date-versioned rows** (budgets, salary): a change applies from the current
  month, and past months keep their values.
- **Frontend style:** inline styles, and no new dependencies without a reason.
- **Colours live in `frontend/src/theme.css`**, one set of names for each look (Classic, the default,
  Sky blue and Dark). Components use the names and the shared styles in `lib/ui.js`, never a colour of
  their own; `theme.test.js` and `lib/ui.test.js` check that, the contrast and the text sizes.
- **What needs attention is the server's call** (`Attention`): over, short or heading over, in that order.
- **One definition per figure.** Savings rate = (salary − spent) ÷ salary, with investments
  counted as kept. "Typical month" = per-category median of the last 6 complete months
  (`TypicalSpend`). Current-month figures are measured to the last entry when data is behind
  (`Freshness`). "Everyday spent" is one sum for today, a week or a past month, and what
  went above a commitment is always shown apart from it (`FlexibleMoneyService`).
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
  - Cover every way a number is written: plain, with either comma style, and with Java's
    underscores.
  - Check the commit messages too (`git log --format=%B main..HEAD`). Never name a flagged figure,
    or say what it matched, in a message or a public file.
- **The database is the only copy of expenses logged in the app.** Never `docker compose down -v`,
  drop or reset `eip`, or try things out on it: use a scratch database. Back up before a migration
  reaches it.
  - The API uses `eip` unless told otherwise, so start a branch's code with another one:
    `docker exec eip-pg createdb -U postgres eip_try`, then `EIP_DB_NAME=eip_try ./mvnw spring-boot:run`.
- **Never ask for or handle API keys in chat.** Keys live in the server's `.env`, entered over
  SSH by the owner.
- **Demo:** read-only role, with its own budget-capped AI key. It's updated only when the
  owner asks.

- **Local servers answer this computer only** (`127.0.0.1`), because development has no sign-in.
  Tailscale Serve is the one way in from the phone; never `tailscale funnel`.

## Known traps

- **CORS:** a new HTTP method on an endpoint must also be added to `CorsConfig`, or the
  browser's preflight fails. Tests that skip CORS won't notice, so check in a real browser.
- **Node 26 test setup:** Node's built-in `localStorage` shadows jsdom's in vitest, and
  `src/test-setup.js` supplies a working one.
  CI runs Node 22, which keeps jsdom's: its methods can't be spied on, so replace the whole
  `localStorage`. `NODE_OPTIONS=--no-experimental-webstorage npm test` runs the tests as CI does.
- **Service workers** don't register in the Claude desktop app's browser pane, on any page. Check
  opening without the server in a real Chrome with a temporary profile.
- **Testing locale formats:** Node's `en-IN` date and number formats differ from browsers. Use
  the hand-built formatters in `lib/format.js`.
- **Mockito:** don't create mocks inside another stubbing. Use plain records for projection rows.
