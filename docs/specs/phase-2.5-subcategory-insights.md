# Phase 2.5 · Subcategory Insights + Learned-Rule Export — Spec

_Status: draft for review · the consumption side of Phase 2 (audit/enrich/review built the data; this makes it visible)_
_Depends on: Phase 2 Tasks 1–3 complete (they are: 891 auto-confirmed + 230 human-confirmed + 1 rejected = full coverage; 78 learned rules in `merchant_map`)_

---

## 1 · Goal & scope

Two deliverables, one small phase:

1. **Subcategory insight in the dashboard.** Every expense row now carries a trusted
   `subcategory`, but the app still stops at the 11 top-level categories. Add a
   per-category subcategory breakdown — the "within Eat Out/Order, how much is
   Restaurant vs Delivery vs Snacks?" answer the whole categorization effort was for.
   (e.g. Restaurant vs Delivery vs Snacks spend all-time — a split the category view
   can't show.)
2. **Learned-rule export (hardening).** The 78 human-taught `merchant_map` rules live
   only in the live DB volume — `docker compose down -v` would erase 230 confirms' worth
   of teaching. Export them to a committed file, re-appliable on rebuild.

**In scope (v1):**
1. `GET /api/summary/by-subcategory` — aggregate endpoint (SQL GROUP BY/SUM, service math, thin client — the standing hybrid discipline).
2. Drawer integration: a subcategory summary strip inside the existing drill-down drawer (bars + share), with click-to-filter of the row list.
3. `backfill/export_merchant_map.py` → `data/merchant_map_learned.txt` (committed), and `apply_merchant_map.py` extended to restore it.
4. Tests at the established layers (repo IT, service unit, MockMvc contract, one FE component test).

**Explicitly NOT in scope:** subcategory *budgets*; subcategory trend-over-months; merchant-level analytics (top-merchants view — tempting, defer); editing subcategory from the drawer (the Review view owns writes); any schema change or Flyway migration (**none needed — this phase is read-only + one script**).

---

## 2 · Key decision: where the insight lives — inside the drawer, not a new view

**Chosen: extend the existing drill-down drawer with a subcategory summary strip. No new route, no View 4.**

**Reasoning.** The drawer already *is* the "inside one category" surface — it has the
month + category + txnType context, and users already reach it by clicking any bar,
donut slice, or budget row. The missing layer is aggregate: the drawer jumps from the
category total straight to raw rows. A summary strip between them (per-subcategory
bars with totals and % share) completes the drill hierarchy: category → subcategory →
rows. Clicking a subcategory bar filters the visible rows to it (client-side,
presentation-only — the totals still come from the endpoint; clicking again clears).

**Trade-off.** No standalone "subcategory overview across all categories" page. That's
acceptable: the donut (View 2) already ranks categories; the natural question flow is
top-down, and each category's subcategory set is disjoint anyway — a cross-category
subcategory page would just be eleven small tables stacked.

**Anti-pattern avoided:** a new top-level view for every new dimension. Views should map
to questions ("am I on budget?", "where did it go?", "is it trending?"), not to columns.

---

## 3 · Endpoint contract

```
GET /api/summary/by-subcategory?month=YYYY-MM&category=<name>&txnType=<optional>
```

```json
{
  "month": "2026-07",
  "category": "Eat Out/Order",
  "txnType": "expense",
  "currency": "INR",
  "total": 1234.00,
  "items": [
    { "subcategory": "Restaurant",       "total": 900.00, "txnCount": 7, "pctOfCategory": 72.9 },
    { "subcategory": "Snacks/Beverages", "total": 234.00, "txnCount": 5, "pctOfCategory": 19.0 },
    { "subcategory": null,               "total": 100.00, "txnCount": 1, "pctOfCategory": 8.1 }
  ]
}
```

- `month` + `category` required (400 on blank, same as the transactions endpoint);
  `txnType` optional with identical semantics to `GET /api/transactions` (null = all
  types, `expense` for spend drawers, `investment` for the Investment row — Investment's
  SIP/Stocks/Gold split is a first-class use of this endpoint).
- Ordered by `total` desc; the `null` bucket **always last** regardless of size.
- `pctOfCategory` is service math (never SQL), HALF_UP to 1 decimal; guard the
  zero-total month (empty items, no divide-by-zero — same discipline as run-rate §6).
- Unknown category / empty month → 200 with empty items, not an error.

## 4 · Trust semantics — reuse the gate's line, don't invent a new one

A subcategory label only counts under its name when the row's categorization is
**trusted**: `categorization_status IN ('AUTO_CONFIRMED','HUMAN_CONFIRMED')`. Everything
else — `PENDING_REVIEW` (unverified guess), `REJECTED` (human said wrong), `NULL`
(never enriched; includes future loads before their first enrich run) — buckets under
the `null` subcategory, which the UI renders as **"(uncategorized)"**.

**Why:** the ConfidenceGate + review flow already define exactly one trust boundary.
Analytics must not soften it (counting pending guesses as fact) or duplicate it (a
second, drifting definition). SQL implements it as a `CASE` on status feeding the
GROUP BY, so **the amounts always stay in the split** — an untrusted *label* never
hides real *money*.

**Invariant (tested):** `sum(items[].total)` equals the category's total for the same
month/txnType filter — the same data-honesty rule every other view obeys. Rows are
never dropped, only re-bucketed.

---

## 5 · Drawer UI

Between the drawer header (total/count) and the row list:

- One slim horizontal bar per subcategory: name · total (fmtINR) · `pctOfCategory`,
  bar width = share, palette consistent with the existing category colors.
- `null` renders as *"(uncategorized)"*, muted, last.
- Click a bar → filter the row list to that subcategory (client-side `.filter()` on the
  already-fetched rows; "(uncategorized)" filters to rows whose subcategory is null **or**
  whose label is untrusted — match the endpoint's bucketing so counts agree). Click
  again (or a small ✕) → clear. Filtering is presentation-only; totals never recompute
  client-side.
- Loading/error states mirror the drawer's existing ones. If the summary call fails,
  the row list still renders (the strip degrades, the drawer doesn't).

## 6 · Learned-rule export (the hardening half)

- **`backfill/export_merchant_map.py`** — dumps table rules where `merchant IS NOT NULL`
  (i.e. review-learned; curated file rules stay match-only and are already committed) to
  **`data/merchant_map_learned.txt`**, pipe-delimited with the merchant column:
  `pattern | Category | Subcategory | Merchant`, sorted by pattern for stable diffs.
  Patterns are exported **verbatim** (round-trip fidelity — never re-derived from the
  merchant name).
- **`apply_merchant_map.py`** — extended to accept the optional 4th field and to apply
  both files (curated then learned) when run with no args. Upsert stays idempotent.
- **Source-of-truth line (unchanged from Task 3):** the *table* is the runtime source of
  truth; the export is committed **provenance/backup**, regenerated after review
  sessions — not a hand-edit surface. Add to the rebuild runbook: flyway (app boot) →
  `load.py` → `reclassify.py` → `recategorize.py` → `apply_merchant_map.py` → `enrich`.
- Gitignore exception for the new file, alongside the curated one.

**Privacy note (decide consciously):** learned rules contain merchant names from your
descriptions (local shop names, "pharmacy"…). Same sensitivity class as the already-committed
`merchant_map.txt` patterns — but eyeball the first export before committing it.

---

## 7 · Testing

- **Repository IT** (Testcontainers, Flyway schema): trusted rows group under their
  subcategory; PENDING/REJECTED/NULL rows land in the null bucket **with amounts
  intact**; txnType filter honored; ordering (total desc, null last) asserted.
- **Service unit:** pct math incl. rounding; zero-total month; split-sum == category
  total invariant; blank-category 400.
- **MockMvc contract:** JSON shape above; `subcategory: null` serialized (not dropped);
  400s on missing params; empty-month 200.
- **FE (vitest):** the strip renders one bar per item with "(uncategorized)" last; click
  filters the row list and click-again clears.
- **Export script:** golden-file test optional; at minimum `py_compile` + a manual
  round-trip in the runbook (export → wipe a scratch table → apply → identical rows).
- No live API anywhere (this phase never calls the LLM).

## 8 · Acceptance criteria (definition of done)

- [ ] `GET /api/summary/by-subcategory` returns the §3 shape; ordering + null-bucket + trust semantics as §4.
- [ ] Split total always equals the category total for the same filters (tested).
- [ ] Drawer shows the strip for every category incl. Investment (via txnType) and Rent (single "(uncategorized)"/empty state — no crash on a category with no children).
- [ ] Click-to-filter works and clears; row counts agree with the strip's `txnCount`.
- [ ] `export_merchant_map.py` writes `data/merchant_map_learned.txt` (78 rules today); `apply_merchant_map.py` restores it idempotently; file committed after eyeball.
- [ ] No schema change, no Flyway migration, no live-API call; reconciliation untouched (read-only phase — re-run it once as proof).
- [ ] Full suite green (backend + FE); new tests at all four layers above.

## 9 · Guardrails

- **Never drop money from the split.** Untrusted labels re-bucket; amounts stay. If the
  invariant test can't be made to pass, the bucketing rule is wrong — fix the rule, not
  the test.
- The drawer must keep working when the summary endpoint fails or returns empty
  (Investment before any enrich of investment rows, future un-enriched months).
- Show the first `merchant_map_learned.txt` before committing it (merchant names).
- No client-side aggregation — the strip's numbers come from the endpoint only.

## 10 · Runbook

```bash
# backend + frontend as usual; then:
curl 'localhost:8080/api/summary/by-subcategory?month=2026-07&category=Eat%20Out%2FOrder&txnType=expense'
# drawer: open any category from Budget-vs-Actual / donut → strip renders → click a bar → rows filter

# learned-rule export (after any review session)
backfill/.venv/bin/python backfill/export_merchant_map.py     # -> data/merchant_map_learned.txt
git diff data/merchant_map_learned.txt                        # eyeball, then commit

# proof nothing moved
backfill/.venv/bin/python backfill/reconcile_sql.py data/raw/*.csv
```
