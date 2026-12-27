# Phase 13 — Simplify: intent

Status: **Approved** by the owner. This is the intent for the whole phase; each step
gets its own spec (and, once the spec is approved, a plan) in this folder.

## Problem

The numbers are right — every figure reconciles to the source sheet — but the app is hard to
use day to day. A product review in December 2026 found:

- **Stale data looks current.** Nothing says when the last entry was. When entries stop a week
  before today, the current month treats the missing days as ₹0: the per-day figure and the
  month-end pace are worked out against today's date.
- **"Saved %" means two different things.** The Overview's salary card leaves investments out;
  the Advisor counts them. A month with a large investment shows "below your target" on the
  Overview while the money was in fact kept.
- **Budgets don't match real spending.** They're typed in by hand, and several are far above
  or below a typical month, so red and green bars carry little meaning.
- **Too much on one screen, in internal terms.** The Overview runs to about 4.5 phone
  screens and ~77 amounts, with labels like "View 1", "proj ~", "partial" and "caps";
  spent and invested appear twice.
- **Too many places to go.** Seven tabs plus a toggle; on a phone the menu wraps to three rows
  and pushes content halfway down the first screen.
- **A chore with little payoff.** The Review queue holds 100+ items that only refine
  subcategories, which change no budget or salary figure.
- **Logging happens elsewhere.** Entries are kept in a spreadsheet and exported, so nothing in
  the app is a reason to open it daily.
- **Big one-off purchases aren't planned for**, so the occasional month overshoots the salary.

## Outcome

Open the app and within five seconds know three things: **how much can I safely spend today,
can I afford this, and what needs my attention.** Every number means one thing everywhere, and
says how fresh it is when the data is behind.

Observable success:

- Home answers those three questions on the first screen of a 375 × 812 phone.
- One definition of savings rate, used by every screen.
- When entries are behind, the app says so and its current-month figures are labelled "as of"
  the last entry.
- Four navigation items or fewer.
- A reason to come back weekly (check-in), and logging that doesn't need a manual export.

## Users

- **The owner** — one salaried person with monthly commitments (rent, family support, a SIP)
  who wants to know what's left and act on it.
- **Demo visitors** — read-only, synthetic data.

## Constraints

- Real financial data never enters this public repo. Specs, tests and fixtures use invented
  numbers; the real-data scan (and a check for salary figures) runs before every push —
  branches included, because pushed branches are public too.
- The hide-salary switch keeps covering every new salary-derived figure.
- No new categories.
- The server computes; the client formats.
- Settings stay date-versioned: a change applies from the current month, past months keep
  theirs.
- The demo stays read-only; its AI key stays budget-capped.
- Guidance, not financial advice: general budgeting principles only.

## Decisions shared by every step

1. **Savings rate = (salary − spent) ÷ salary.** Investments count as kept. Shown as
   "kept X%: Y% invested + Z% unspent". Over several months: Σ kept ÷ Σ salary, each month
   with its own salary.
2. **Freshness.** The last entry is the latest entry dated today or earlier. Data is *behind*
   when that is two or more days ago; then current-month figures are worked out as of the last
   entry and say so.
3. **Typical month** = per-category median of the last 6 complete months — the definition the
   salary card already uses. Averages stay as background detail.
4. **Flexible money** (13.3) = salary − commitments − set-asides; *safe to spend per day* =
   flexible money left ÷ days left. From 13.3 the "Can I afford it?" check uses this same
   figure (today it has its own formula).
5. **Navigation** (13.2): Home · Activity · Plan · Insights, an add button on every screen,
   and an eye icon for hide-salary.
6. **Plain language.** No internal terms on screen; the 13.1 spec holds the word list.

## Steps

| Step | What | Branch |
|---|---|---|
| 13.1 Trust fixes | Freshness, one savings definition, budgets from the typical month, plain language | Short branch, merged when done |
| 13.2 Home and navigation | Home answers the three questions; four tabs; add anywhere; "Can I afford it?" on Home | `redesign` |
| 13.3 Flexible-money plan | Commitments, set-asides for big purchases, one flexible number; affordability uses it | `redesign` — merged together with 13.2 |
| 13.4 Habits | Quick add as the main way to log, on the phone too; lighter review; weekly check-in and month-end wrap-up | Short branch per part |

## How each step is built

Adapted from Anthropic's AI-native SDLC for a one-person project. The owner holds every
approval gate.

1. **Spec** (`13.x-…-spec.md`): requirements and design, with concerns flagged. Owner approves.
2. **Plan** (`13.x-…-plan.md`, written in plan mode): files to change, order, risks, and the
   tests that prove it. Owner approves.
3. **Build**: bug fixes start with a failing test, committed before the fix. Claude runs the
   full test suites and checks the change in a browser (desktop and phone width) before
   handing over.
4. **Review**: pull request, CI, and a Claude code review; the owner tries it on the local
   server and merges.
5. **Ship**: the demo is updated only when the owner says so.
6. **Learn**: what went wrong or was corrected goes into the repo's CLAUDE.md, so it isn't
   repeated.

## Open questions

- 13.3: how big the set-aside is, and which purchases draw on it.
- 13.4: spreadsheet sync or in-app quick add as the main way to log? **Decided 27 Dec 2026: quick
  add in the app.** Sync is dropped; the spreadsheet is imported one last time.
- Should the demo's synthetic data roll forward so the demo always has a current month? It
  changes how the 13.2 Home looks in the demo.
