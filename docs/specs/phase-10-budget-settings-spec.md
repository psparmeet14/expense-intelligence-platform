# Phase 10 — Budget settings (edit budgets in the app)

## Objective

A **Budgets** tab where the owner sets each category's monthly budget. Budgets drive the
Overview's red/green bars, run-rate projections, the averages table and the Advisor's
"can I afford it?" verdict — until now they could only change through a SQL seed file.

## Behaviour

- Lists all 11 categories with: the budget in effect **this month** (or none), since when it
  applies, and the trailing-12-month average spend as a sanity anchor.
- **A change applies from the current month onward.** Past months keep the budget they had,
  so history and past red/green bars never move. Editing the same category twice in one
  month just replaces this month's value.
- Clearing a value **removes** the budget from this month on (the category drops out of
  budget-vs-actual). Any category may gain a budget, including ones unbudgeted today
  (Utilities, Home, Rent, Health/Fitness).
- **Investment is a target** (meet it = good), every other category a cap (stay under =
  good) — the existing rule, now in one place (`GoalType.forCategory`).
- The demo can view the page; saving is owner-only (403 otherwise).

## Data model — no migration

`category_budget` already versions budgets by `effective_from` / `effective_to`, and every
reader asks "which row is active on the 1st of month M". Setting category C from month M:

1. The row active at M:
   - starts at M → update its amount in place (or delete it when removing);
   - started earlier → end it (`effective_to = M − 1 day`).
2. A new row `(C, M, amount, effective_to NULL)` when an amount is given.
3. Rows starting after M (none are created today) are deleted, so exactly one row is active
   in any month from M on.

The R__ seed stays `ON CONFLICT DO NOTHING` on `(category, 2025-03-01)`: an ended or removed
default is never resurrected by a later deploy.

## API

- `GET /api/budgets` → `{ month: "2026-12", currency, items: [{ category, goalType,
  budget | null, since | null }] }` for all 11 categories, in taxonomy order.
- `PUT /api/budgets` with `{ budgets: [{ category, budget | null }] }` — only the listed
  categories change; an unchanged value is a no-op. All-or-nothing (one transaction).
  Returns the GET shape.
- Validation → 400/422 ProblemDetail: unknown or duplicate category, budget ≤ 0, more than
  2 decimals, or above 99,99,99,999.99 (the column's DECIMAL(12,2) range).
- Concurrency: last write wins per category. Partial updates mean two tabs editing
  different categories never clobber each other; one user, so no version check.

## UI

One card: a row per category (name, ₹ input, "avg ₹X/mo" and "since Mon YYYY" hints), a
target badge on Investment, Save (enabled only when something changed) and Reset. Only
changed rows are sent. After a save, every other view refetches (same `dataVersion` bump
as Add/Advisor). Stacks to one column under 640px.

## Tests

Integration (real Postgres): change mid-history leaves the past month's budget untouched
and the current month changed; same-month re-edit updates in place; removal; adding a
budget to an unbudgeted category; future rows dropped; all-or-nothing on a bad item.
Controller contract + security (demo PUT 403, owner PUT needs CSRF). Frontend: renders
rows, sends only changed rows, blank → `null`, read-only disables Save.

## Deliberately out

- Choosing a different effective month (e.g. "from next month") — current month only.
- Per-month overrides of past months; budget history view.
- Category goal types as data (Investment stays the one target).
