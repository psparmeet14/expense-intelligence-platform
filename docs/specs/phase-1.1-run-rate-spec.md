# EIP — Phase 1 v1.1: Run-Rate Projection Spec

**Goal:** Project the in-progress month's spend to a month-end estimate so budget-vs-actual stops reading misleadingly "under" early in the month. Status is driven by the *projection* (will you blow the budget at this pace?), not by partial actuals.

**Scope:** Enhances the existing budget-vs-actual view for the **current month only**. Complete months are unchanged (projection = actual). No schema change.

---

## 1. The core decision: to-date vs committed

You flagged this. Here's the decision, made, with the reasoning — because it's not a tuning preference, it's the difference between a working feature and a broken one.

**Naive linear run-rate** — `projected = actual_to_date / days_elapsed × days_in_month` — extrapolates *everything*, including lumpy fixed costs. On your data that produces nonsense:

| Category (July, day 7 of 31) | Actual to-date | Naive projection | Reality |
|---|---|---|---|
| **Rent** (paid ₹23,000 on day 1) | 23,000 | 23,000 / 7 × 31 = **₹101,857** | You pay rent once. It's ₹23,000. |
| **Eat Out** (₹2,100 over 7 days) | 2,100 | 2,100 / 7 × 31 = **₹9,300** | Reasonable — this scales with days. |

Naive says you'll pay rent 4.4× and flags Rent 342% over budget. That's not a rounding error; it's the model being wrong about the *kind* of spending.

**The fix — committed-aware projection.** Split categories into **fixed** (lands on known dates at known amounts: rent, investment, subscriptions, utilities) and **variable** (scales with days: groceries, eat-out, transport):

```
projected(category) =
  FIXED    → full-month recorded amount (incl. pre-filled future rows), NOT extrapolated
  VARIABLE → variable_to_date / days_elapsed × days_in_month
```

This directly answers your to-date-vs-committed question: **pre-filled future subscription rows are treated as committed — counted at face value, not excluded and not extrapolated.** Only discretionary variable spend is projected from to-date pace.

**Recommendation: committed-aware. Not optional.** Naive linear is an anti-pattern *specifically* because your spend is front-loaded with fixed costs (rent + investment on day 1). The extra logic is the minimum bar for the feature to not actively mislead.

*Trade-off:* committed-aware needs a fixed/variable classification (one more config set). That's the cost, and it's small — it reuses the exact service-config pattern you already have for `goalType` (cap/target). No schema change.

---

## 2. Decisions made

| Decision | Choice | Why |
|---|---|---|
| **Projection model** | Committed-aware (fixed at face value, variable extrapolated). | §1. |
| **Fixed/variable classification** | Service-layer config set, like `goalType`. | No schema churn; easily tuned; consistent with the established pattern. |
| **Where it lives** | Extend `/api/summary/budget-vs-actual` with projection fields, populated only for the current month. | Same view, added dimension — not a new endpoint. Business math in `SummaryService`; SQL supplies raw sums. |
| **Status source** | For the current month, status = **projected** vs budget. | The whole point: "on pace to go over," not "under so far." |
| **Complete months** | `partialMonth=false`, projection fields = actual (or null). | Run-rate is meaningless for a finished month. |

---

## 3. Proposed fixed/variable classification (confirm/tune in config)

| Fixed (counted at face value) | Variable (extrapolated) |
|---|---|
| Rent, Investment, Utilities, Bills | Groceries, Eat Out/Order, Transport, Shopping & Salon, Miscellaneous |

- **Utilities/Bills as fixed:** they recur monthly and land as a lump, so extrapolating them mid-month distorts. Amount varies month-to-month, but *within* a month they're a single event → treat as fixed. Confirm this matches your pattern.
- **Home** is unbudgeted (no run-rate needed); classify variable if it ever gets a budget.
- This is a service config `Set<String> FIXED_CATEGORIES` — one line to change.

---

## 4. API changes — `GET /api/summary/budget-vs-actual?month=`

Add to the response envelope and each item. Populated with real projection only when `partialMonth=true`:

```json
{
  "month": "2026-07", "currency": "INR",
  "partialMonth": true, "daysElapsed": 7, "daysInMonth": 31,
  "items": [
    { "category": "Eat Out/Order", "budget": 8000.00, "actual": 2100.00,
      "goalType": "cap", "status": "UNDER",
      "projectedActual": 9300.00, "projectedPctUsed": 116.3, "projectedStatus": "OVER" },
    { "category": "Rent", "budget": 23000.00, "actual": 23000.00,
      "goalType": "cap", "status": "MET-ish",
      "projectedActual": 23000.00, "projectedPctUsed": 100.0, "projectedStatus": "UNDER" }
  ]
}
```
- Existing fields (`actual`, `status`, `delta`, `pctUsed`) stay = *actual-to-date* (don't repurpose them; the UI shows both).
- New fields carry the projection. For complete months: `partialMonth=false` and `projected* = actual`/null.
- Raw numbers + `currency`; client formats en-IN.

---

## 5. Aggregation (hybrid, as established)

SQL supplies two sums per category; the service does the projection:
```sql
-- variable categories: to-date only
SELECT category, SUM(amount) AS actual_to_date
FROM transactions
WHERE to_char(txn_date,'YYYY-MM') = :month AND txn_type='expense'
  AND txn_date <= :today
GROUP BY category;

-- fixed categories: whole month (includes pre-filled future rows)
SELECT category, SUM(amount) AS actual_full_month
FROM transactions
WHERE to_char(txn_date,'YYYY-MM') = :month AND txn_type='expense'
GROUP BY category;
```
`SummaryService` then applies the fixed/variable rule, computes `projectedActual`, `projectedPctUsed`, `projectedStatus`. Investment (goalType=target) is fixed → projected = recorded; status MET/SHORT against target as today.

---

## 6. Edge cases
- **`daysElapsed = 0`** (first of month): can't extrapolate variable → return `projectedActual = actual`, flag `tooEarlyToProject: true` (or just suppress projection in UI). No divide-by-zero.
- **`days_in_month`**: use real calendar length (28/29/30/31).
- **"Today"**: server clock, IST. The partial-month pill already derives from this — reuse the same source of truth.
- **A variable category with a pre-filled future row**: excluded from the to-date sum by `txn_date <= today`, so it won't inflate the extrapolation (and isn't double-counted). Acceptable.
- **Transfer/investment rows**: `txn_type='expense'` filter already excludes transfers; investment handled via its fixed classification.

---

## 7. Frontend
- Current-month budget bars show **two segments**: solid = actual-to-date, lighter/dashed extension = projected-to-month-end, against the budget reference line.
- **Bar color = `projectedStatus`** (are you on pace to breach?), with actual shown as the solid fill so you see both "spent so far" and "heading toward."
- Show `daysElapsed / daysInMonth` and a "projected" label near the partial-month pill.
- Complete months: unchanged (no projection segment).

---

## 8. Testing
- **Service unit tests (the important ones):** fixed category not extrapolated (the Rent case — projection == recorded, not ×31/7); variable category extrapolated correctly (Eat Out 2100/7×31=9300); `daysElapsed=0` guard; complete-month → projection=actual; `projectedStatus` flips to OVER when pace exceeds budget though actual is still under; month-length correctness (test a 30- and 31-day month).
- **Contract test:** partial month includes projection fields with correct types; complete month has `partialMonth=false`.
- Keep the existing 48 tests green.

---

## 9. Definition of done
- [ ] Budget-vs-actual returns committed-aware projection fields for the current month; complete months unchanged.
- [ ] Fixed categories are not extrapolated; the Rent-style distortion is gone (unit-tested).
- [ ] Current-month status reflects projected pace, not partial actual.
- [ ] Frontend shows actual + projected segments, colored by projected status.
- [ ] Fixed/variable classification lives in one config set, documented.
- [ ] Tests above green; existing suite untouched.

---

## Build note
Single vertical on an existing endpoint + view. Do the `SummaryService` projection logic and its unit tests **first** (the Rent case is the one that proves the model is right), confirm the JSON before touching the chart, then add the bar segment. The math is where the correctness lives; the chart is presentation.
