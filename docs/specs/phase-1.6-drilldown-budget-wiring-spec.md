# EIP — Drill-Down: Wire Budget vs Actual Rows (frontend-only reuse)

**Goal:** Clicking a Budget vs Actual bar/row opens the same transaction drawer used
in Category Breakdown, filtered to that category + the correct txnType. No new
endpoint, no schema change — this is wiring an existing interaction onto a second
view.

## Scope
- Frontend only. Reuse the existing drawer component and `GET /api/transactions`
  endpoint (with its `txnType` filter) as-is.
- Applies to ALL Budget vs Actual rows, including Investment (goalType=target) —
  this is the one view where Investment gets a drill-down at all, since Category
  Breakdown excludes it by design.

## Behavior
- Click a bar/row in Budget vs Actual → open the drawer with:
  - `category` = that row's category
  - `txnType` = 'expense' for cap rows, 'investment' for the target row
    (mirror whatever filter Category Breakdown's drill-down already uses per type
    — do not hardcode 'expense' for every row, or Investment's drawer will be empty)
  - `month` = the currently selected month (same source as the rest of the dashboard)
- The drawer shows the underlying **recorded** transactions for that category +
  month + txnType (never a synthetic/extrapolated run-rate number).
- Reuse the exact same drawer component/markup as Category Breakdown's drill-down.
  Do not fork a second implementation.

## Edge cases
- Zero-actual categories (e.g. a variable category with 0 spent to-date in a partial
  month) → clicking opens the drawer showing an empty state, not an error.
- Unbudgeted categories (Utilities, Home, Rent — no budget row exists) are naturally
  out of scope; nothing to wire since there's no row to click.

## Testing
- One frontend check: click each row type (a cap category AND the Investment row)
  and confirm the drawer opens with the correct filtered, non-empty (where
  applicable) transaction list of recorded rows.
- No new backend tests needed — the endpoint is already covered by the Phase 1.5
  contract tests.

## Definition of done
- [x] Clicking any Budget vs Actual row (cap or target) opens the drawer, correctly
      filtered by category + txnType.
- [x] Investment row's drill-down works and shows investment transactions (proving
      the one view where Investment gets inspectable detail).
- [x] Drawer shows recorded transactions (not a synthetic projection); for variable
      categories this equals actual-to-date, for fixed categories it equals the full
      recorded month by definition.
- [x] No backend changes; no duplicate drawer implementation.
- [x] Verified in browser for both a cap category and Investment; committed.
