# Phase 12 — Salary: what's left this month (+ hide toggle)

## Objective

Answer "how much of this month's salary is left, and what can I still spend?" at the top of
the Overview — with a one-tap toggle that hides every salary-derived number from the screen.

## Salary

- **One home**: a date-versioned `salary` table (like `category_budget`). It replaces
  `user_profile.monthly_income` — V6 copies that value over (applying it to every recorded
  month) and drops the column, so the Advisor and the Overview read the same number.
- **Editing** (Salary & budgets tab): a change applies from the current month onward — past
  months keep the salary they had, so a raise doesn't rewrite what you saved. "Use for all
  months" replaces the whole history with one value (first-time setup, or a correction).
- `GET /api/salary` → `{ month, salary | null, since | null }`;
  `PUT /api/salary` `{ salary, allMonths }` — owner-only, CSRF, 422 for ≤ 0 / > 2 decimals /
  out of DECIMAL(12,2).

## The month card — `GET /api/salary/month?month=YYYY-MM`

Server-computed (the client only formats):

- `left = salary − spent − invested`. Spent = expense flow (rent and home support included;
  card-bill transfers excluded — their purchases are already counted). Invested is money out
  of the account too, shown separately as saved, not gone.
- **Past month**: `savedPct = left / salary`, against the profile's savings target.
- **Current month** adds:
  - `committed` — Rent, Home and Investment usually land as one payment a month; whatever
    of last month's amount hasn't been recorded yet this month is held back, so "left" isn't
    inflated before rent is paid.
  - `perDay = (left − committed) / days left (today included)` — the number to act on.
  - `typicalMonth` — what a usual month costs outside Rent/Home: the **sum of each other
    expense category's median** over the last 6 complete months (empty months count as 0).
    Medians per category shrug off one-offs: one big purchase in a month doesn't make every
    month look expensive.
  - `projectedLeft = left − committed − typicalMonth × daysLeft / daysInMonth` — month-end
    forecast at the usual pace; negative = short.
- No salary set → the card invites setting one.

Also fixes the run-rate classification: **Home** is a monthly lump (like Rent), so its
projection is face value, not the lump ÷ days elapsed × days in the month.

## Hide toggle

A header button ("Hide salary" / "Show salary"), remembered per device (localStorage). When
hidden, every salary-derived figure is masked: the month card (salary, left, per-day,
forecast, saved %, and the bar, whose proportions would reveal the salary), the salary field
on Salary & budgets, and the Advisor's income-derived numbers (savings rate, the
affordability breakdown, the salary line in the profile). Spending and investment totals
stay visible — they aren't salary. It is a screen-privacy switch, not access control: anyone
using the app can switch it back, and free-text AI answers (Ask, "Explain in words") are not
rewritten.

## Tests

Integration (real Postgres): salary versioning (this month on, past untouched; all-months
reset; validation); V6 copies the profile income and drops the column. Unit (fixed clock):
left/committed/perDay/typical-month medians/projection; past-month saved %; no salary.
Advisor reads salary from the new table. Contract + owner-only PUT. Frontend: card values and
states, toggle masks and persists, salary editing.
