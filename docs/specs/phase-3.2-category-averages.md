# Phase 3.2 — Category Averages ("what does a normal month cost me?")

_Small read-only analytics feature. No writes, no AI, no schema change. Fits the existing hybrid-aggregation pattern. Recommended before Phase 4 (becomes its 6th tool for free)._

---

## Objective

A dashboard section showing, per category, the **average monthly spend** — the baseline the current views lack. Budget-vs-actual shows one month; trend shows shape; this shows "normal," and against budget it answers "is this budget realistic, or is this category structurally over?"

## The four correctness rules (this is the spec; the endpoint is trivial)

1. **Complete months only.** The in-progress month (currently 2026-07) is excluded from all averages — a partial month drags every mean down. Reuse the existing partial-month detection (run-rate feature already identifies it). The response must state the window it used.
2. **Zero months count.** Per-category monthly series is built over **all complete months in the window**, with 0 for months with no spend. Dividing by active-months-only would overstate irregular categories (memberships, annual payments). A zero-spend month is a real data point.
3. **Mean AND median, both.** One-off spikes distort means over 17 months. Return both; the UI shows both. The mean–median gap is itself the signal: large gap = spiky category (inspect outliers), small gap = stable baseline. Do not pick one and hide the other.
4. **Trailing-12 headline, all-time secondary.** `avg12` (last 12 complete months) is the primary number — recent behavior. `avgAll` (all complete months) is secondary. The delta between them is the drift indicator ("Transport avg12 ₹10.2k vs all-time ₹8.1k → growing"). Both windows in one response.

## Scope

- `txn_type='expense'` only. Transfers excluded (money-movement). **Investment shown as its own row/section** with the same math but visually separated — it's a target you want to *raise*, not a cost to cut; mixing it into "expenses to cut" inverts its meaning.
- All 11 categories, including unbudgeted ones (Rent, Home, Utilities, Health/Fitness) — averages are exactly how you'd decide whether those *should* get budgets.

## API

**`GET /api/summary/category-averages`** (no params in v1)
```json
{
  "window12": { "from": "2025-07", "to": "2026-06", "months": 12 },
  "windowAll": { "from": "2025-03", "to": "2026-06", "months": 16 },
  "excludedPartialMonth": "2026-07",
  "categories": [
    {
      "category": "Groceries",
      "avg12": 3450.00, "median12": 3200.00,
      "avgAll": 3100.00, "medianAll": 3050.00,
      "budget": 3000.00,               // null for unbudgeted
      "avg12VsBudgetPct": 15.0,        // null when no budget
      "activeMonths12": 12             // months with any spend, for the sparse badge
    }
  ],
  "investment": { /* same shape, separated */ }
}
```

**Hybrid aggregation, per the house pattern:** SQL produces the category × month SUM series (one GROUP BY over complete months — a projection, not row dumps); Java (`SummaryService`) zero-fills missing category-months, computes mean/median per window, budget deltas. **No math in SQL beyond SUM; no aggregation in React.** BigDecimal throughout; median of an even count = mean of middle two, HALF_UP to 2dp.

## UI

- New **Averages** section on Overview (below the existing views) or a nav item — implementer's call, prefer the section (it's context, not a destination).
- Table, not a chart, in v1: Category | Avg/mo (12m) | Median | vs Budget | All-time avg | drift arrow (avg12 vs avgAll, threshold ±10%). Sort by avg12 desc.
- Row affordances: a "spiky" badge when |mean−median|/median > 25%; a "sparse" badge when activeMonths12 ≤ 3 (don't over-trust that average). Clicking a row can reuse the existing drill-down drawer (nice-to-have, not required).
- Header line: "Based on N complete months (excl. 2026-07)". Honesty about the window is part of the feature.

## Testing

- `SummaryService` unit: zero-fill correctness (category absent in some months), median even/odd counts, partial-month exclusion, window boundaries (12 vs all), budget-delta math, unbudgeted nulls, investment separation, single-complete-month edge (median==mean, no drift).
- MockMvc contract for the response shape.
- One golden-number test: hand-compute one category's avg12 from known seed data; assert exact BigDecimal match (same discipline as reconciliation — a number checked outside the code).

## Acceptance

- [ ] Endpoint returns both windows, both statistics, partial month excluded and named.
- [ ] Zero months verifiably included (test with a gappy category).
- [ ] Investment separated from expense categories in response and UI.
- [ ] Golden-number test green.
- [ ] Averages section renders with drift/spiky/sparse indicators.
- [ ] Registered as a Phase 4 tool candidate: `category_averages()` — note it in the Phase 4 spec's tool list when Phase 4 starts.

## Deliberately out (v1)

- Configurable windows / date-range params (add if NL query needs them).
- Seasonality (month-of-year effects) — real but needs 2+ years of data to mean anything.
- "Recommended budget" suggestions — that's advisor territory; this feature supplies the inputs, not the advice.
