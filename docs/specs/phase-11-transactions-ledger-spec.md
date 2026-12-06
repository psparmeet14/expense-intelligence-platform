# Phase 11 — Transactions ledger (every entry, one list)

## Objective

A **Transactions** tab listing everything recorded, newest first: date, item, amount. Today
entries are only reachable by drilling into one category of one month.

## Behaviour

- **Newest first, grouped by day**, each day headed by what was spent that day.
- **Split entries appear item by item**: "sandwich (140) + juice (35)" shows as *sandwich ₹140*
  and *juice ₹35*, using the confirmed split items (Phase 5). Unsplit entries, and splits still in
  review or rejected, appear as the one original entry. Because a split is only confirmed when
  its items sum exactly to the entry, every day total equals the parent-based totals elsewhere.
- **Labels without the repeated amount**: "fuel (260)" with amount 260 shows as *fuel*.
  Anything else (no amount, a mismatch, "deposit (20k + 5k)") shows as written.
- **Transfers and investments are listed but not counted as spending**: transfers greyed,
  investments tagged; the totals line reports spent and invested separately.
- **Search + filters**: free text over what was bought — the item name, or the merchant of
  an unsplit entry (split items inherit their entry's merchant, which may name another item),
  case-insensitive — plus month and category filters. "juice" finds juice lines, not the
  sandwich that shared its entry; "coffee" doesn't pull in every tea filed under Cafe/Coffee.
- **Paging**: 50 lines at a time, "Load more". Day totals cover the whole day even when a page
  ends mid-day.
- Read-only; the demo can use it. Editing an entry from here is the follow-up.

## API

`GET /api/ledger?page=0&size=50&month=YYYY-MM&category=…&q=…`

```
{ page, size, hasMore, count, totalSpent, totalInvested,
  dayTotals: { "2026-12-06": 435.00, … },          // spent, for the days on this page
  lines: [{ id, txnId, date, label, amount, txnType, category, subcategory, merchant,
            splitItem, entry }] }                     // entry = original text for split items
```

`count` / `totalSpent` / `totalInvested` cover every line matching the filters, not just the
page. 400 for page < 0, size outside 1–200, an unknown category, or a query over 100 chars.

## Implementation

One SQL query over a `lines` view: unsplit parents ∪ confirmed items (joined to their
parent for date, type, category). Filters are built per request (no nullable-parameter
tricks); LIKE wildcards in the search text are escaped. Order: date desc, then category,
entry, item order — stable across pages. No schema change.

## Tests

Integration (real Postgres): split items as lines with the entry kept; unsplit/in-review
splits as one line; label cleaning; totals exclude transfers and investments; full-day totals
across a page cut; month/category/search filters (item-level search, wildcard escaping);
validation. Controller contract; demo can read. Frontend: day groups and totals, split and
transfer rendering, Load more appends, search sends `q`.
