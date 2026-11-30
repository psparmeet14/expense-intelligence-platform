# Expense Intelligence Platform — Phase 1: Read-Only API + Dashboard Spec

**Goal:** A read-only Spring Boot API and React dashboard over the 1,106 backfilled transactions. Three views, shipped well: **category breakdown**, **budget vs actual**, **spending trend**.

**Out of scope:** writes/editing, auth, email ingestion, AI categorization, the purchase advisor. Run-rate projection is a v1.1 note (§8), not v1.

---

## 1. Decisions made up front

| Decision | Choice | Why |
|---|---|---|
| **Aggregation location** | **Hybrid**: SQL does `GROUP BY`/`SUM` (returns small projections, not 1,106 rows); the **Java service layer** computes derived meaning (budget deltas, %used, status, %-of-total). | Pure SQL views bury business logic where it can't be unit-tested, doesn't version with the code, and won't evolve into the Phase 3 advisor. Pure in-memory Java wastes the DB's set-based strength. The split mirrors the project's core principle: compute hard numbers where it's cheapest, layer meaning in tested code. |
| **API → client** | Pre-aggregated endpoints; React renders directly, **no client-side aggregation**. | Your choice. Pairs with the hybrid above — the service already produces render-ready shapes. |
| **Investment handling** | Excluded from "spent" totals (category breakdown, trend's spend line). Appears as its own line in budget-vs-actual and as a separate series in the trend. | `txn_type=investment` is money *moved to assets*, not consumed. Mixing it into "spending" distorts every view. |
| **Numbers in JSON** | Raw numeric values + a single `currency` field. Client formats (`Intl.NumberFormat('en-IN')`). | Returning pre-formatted strings is an anti-pattern — breaks the moment you compute client-side or change locale. |
| **Auth / writes** | None. Single-user, localhost. | Deferred to the SaaS phase. Don't build it now. |

---

## 2. Architecture (Clean Architecture layering)

```
REST controller  →  SummaryService  →  Repositories (JPA)  →  Postgres
 (thin, maps        (business math:      (set-based @Query
  DTOs)              budget status,       aggregates →
                     %used, %-of-total)   projections)
```

- **Domain:** `Transaction`, `Budget` entities; value types `CategorySummary`, `BudgetStatus`, `TrendPoint`.
- **Repository (adapter-out):** aggregate `@Query` methods returning **projections** (interface or record), never entity lists for summaries.
- **Service (application):** `SummaryService` — the only place business logic lives.
- **Controller (adapter-in):** thin; maps service output to response DTOs. No logic.

Stack: Spring Boot 3.x, Java 21, Spring Data JPA, Postgres driver. React via Vite + Recharts.

---

## 3. The three views → four endpoints

**Currency raw, numbers raw. All amounts are `expense` unless stated.**

### `GET /api/months` → month picker source
```json
["2025-03", "2025-04", "...", "2026-06"]
```

### View 1 — Category breakdown · `GET /api/summary/by-category?month=YYYY-MM`
```json
{
  "month": "2026-05", "currency": "INR", "totalSpent": 48210.00,
  "items": [
    { "category": "Eat Out/Order", "total": 9120.00, "txnCount": 22, "pctOfTotal": 18.9 }
  ]
}
```
Excludes investment. `pctOfTotal` computed in the service.

### View 2 — Budget vs actual · `GET /api/summary/budget-vs-actual?month=YYYY-MM`
```json
{
  "month": "2026-05", "currency": "INR",
  "items": [
    { "category": "Groceries", "budget": 5000.00, "actual": 5380.00,
      "delta": -380.00, "pctUsed": 107.6, "goalType": "cap", "status": "OVER" },
    { "category": "Investment", "budget": 23000.00, "actual": 23000.00,
      "delta": 0.00, "pctUsed": 100.0, "goalType": "target", "status": "MET" }
  ]
}
```
- `goalType`: `cap` for expense categories (stay under = good), `target` for Investment (meet/exceed = good). **For v1, hold this as a small configured set in the service** (`Investment` = target, rest = cap) — *not* a schema change. Promote to a `category_budget.goal_type` column when you adopt Flyway.
- `status`: cap → `UNDER` / `OVER`; target → `MET` / `SHORT`. Only the 7 seeded-budget categories appear; unbudgeted ones (Utilities, Home, Rent) are omitted.

### View 3 — Spending trend · `GET /api/summary/trend?from=YYYY-MM&to=YYYY-MM`
```json
{
  "from": "2025-03", "to": "2026-06", "currency": "INR",
  "points": [ { "month": "2025-03", "totalSpent": 41200.00, "totalInvested": 23000.00 } ]
}
```
Two series so the chart shows consumption vs investment over the full 16-month history.

---

## 4. Aggregation approach (concrete)

Repository returns projections; the DB aggregates:
```sql
-- by-category (flow filter excludes investment)
SELECT category, SUM(amount) AS total, COUNT(*) AS txn_count
FROM transactions
WHERE to_char(txn_date,'YYYY-MM') = :month AND txn_type = 'expense'
GROUP BY category;

-- trend (one row per month per flow; service pivots to points)
SELECT to_char(txn_date,'YYYY-MM') AS ym, txn_type, SUM(amount) AS total
FROM transactions
WHERE txn_date BETWEEN :from AND :to AND txn_type IN ('expense','investment')
GROUP BY 1, 2 ORDER BY 1;
```
Service then: computes `pctOfTotal`; joins category totals against `category_budget` to derive `delta`/`pctUsed`/`status`; pivots trend rows into `{month, totalSpent, totalInvested}`.

---

## 5. Frontend (thin, React-learning-friendly)

- **Vite + React + Recharts.** Keep it small — this is real React practice, not a framework showcase.
- **Data fetching:** one custom `useApi(url)` hook (fetch + loading + error). TanStack Query is a clean upgrade later; skip it for v1 to keep the learning surface small.
- **Components:** `MonthPicker`, `CategoryBreakdown` (donut/bar), `BudgetVsActual` (bars, color by status), `SpendTrend` (line, two series). `App` holds the selected-month state and passes it down.
- **No aggregation in React** — map endpoint JSON straight to chart props. Client only formats currency.
- **CORS:** enable it in Spring for the Vite dev origin (`http://localhost:5173`) — classic first-session snag.

---

## 6. Testing (matches your integration-testing habit)

- **Service unit tests** (no DB, fast): budget status logic (`cap` under/over, `target` met/short), `pctOfTotal` math, trend pivot. This is where the business logic lives, so this is where most tests go.
- **Repository integration tests** with **Testcontainers Postgres**: load a small fixture, assert the aggregate queries return correct sums.
- **One MockMvc test per endpoint** for the JSON contract shape.

---

## 7. Build order — vertical slice first

Same de-risking principle as Phase 0: prove the whole stack once before repeating.

1. **Budget vs actual, end-to-end first** — DB query → projection → service → endpoint → React chart. Highest value, exercises *both* tables and your seeded budgets. If anything in the vertical is mis-wired (projection mapping, CORS, JSON shape), you find it here on one view.
2. **Category breakdown** — same pattern, simpler.
3. **Spending trend** — exercises the full 16-month history.

---

## 8. v1.1 note — run-rate (not now)
The current month (Jun 2026) is partial, so budget-vs-actual will read misleadingly "under." Run-rate — project partial-month actual to month-end and compare to budget ("at this pace: ~₹X vs ₹Y budget") — is the natural next addition once these three views are solid. Flagged so the partial-month behavior isn't a surprise; the UI should just label the in-progress month as such for v1.

---

## 9. Definition of done
- [x] Four endpoints live, returning correct aggregates against the real 1,106 rows. — endpoints `dfb0c1e` (months, budget-vs-actual), `2a39d74` (by-category, trend); contract-tested `17b50ee`
- [x] Three views render; the month picker drives all three. — `dfb0c1e`, `2a39d74`, `93a316d`
- [x] Investment excluded from spend views; its own line in budget-vs-actual; separate trend series. — `dfb0c1e` (budget line), `2a39d74` (excluded from breakdown), `93a316d` (separate trend series)
- [x] Service unit tests + repository integration tests green. — service unit `dfb0c1e`/`2a39d74`; Testcontainers + contract tests `17b50ee`
- [x] Runs locally: `compose up` (DB) → Spring Boot → Vite dev server, no manual data steps. — DB compose `9e79ed0`; full stack `dfb0c1e`
