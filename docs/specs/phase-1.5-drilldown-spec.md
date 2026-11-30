# EIP — Phase 1.5: Category Drill-Down (Tier 1) Spec

**Goal:** Click a category in the dashboard → see the underlying transaction rows for that category + month, with their amounts and raw descriptions. Answers "what did I actually spend that on."

**Scope:** One new read-only endpoint + a detail panel. **No schema change** — `merchant`/`subcategory` already exist (null for backfilled rows), and the drill-down reads what's there.

**Explicit non-goal (the Tier-1/Tier-2 boundary):** this does **not** split a remark like `lunch (30) + chocolate (20) + tea (30) + team dinner (957)` into separate items. It shows the row and its raw remark verbatim. Item-level analytics ("how much on coffee this year") is Tier 2 — deferred, LLM-based line-item extraction. Don't build toward it here.

---

## 1. Decisions made up front

| Decision | Choice | Why |
|---|---|---|
| **Response shape** | First **row-level** endpoint — returns transaction records, not aggregates. | Every prior endpoint returned computed summaries; this returns detail. Still read-only, still no client-side aggregation. |
| **Field exposure** | Lean DTO allow-list: `date, amount, txnType, subcategory, merchant, description`. **Never** expose `txn_id, raw_ref, dedup_key, source, confidence, created_at`. | Leaking internal/audit columns couples the API to the storage schema and is an over-exposure anti-pattern. The DTO is a deliberate contract, not `SELECT *`. |
| **Service placement** | New `TransactionQueryService` — **not** bolted onto `SummaryService`. | This is a detail read, not a summary. Keeping it separate honors SRP; `SummaryService` stays "aggregation + business math" only. |
| **Default sort** | `txn_date` ascending (chronological within the month). | The remark text is the payload; a chronological timeline is how you actually recall a month. Amount-desc is a trivial optional toggle (surfaces the big-ticket rows first) — note it, don't require it. |
| **Category-type handling** | Filter by `month + category`, return all rows in it regardless of `txn_type`. | Drill-down must work for the Investment line too (reached from budget-vs-actual). A category maps to one type in practice; don't hardcode `expense`. |

---

## 2. The day-grain caveat — state it in the UI

Backfilled history is at **category/day grain**: one cell (one category, one day) became **one** transaction row, with the day's remark blob in `description`. So drill-down on June "Eat Out" returns roughly one row *per day that had eat-out spend* — each row is that day's **total** with a remark listing what made it up:

```
Jun 3 · ₹1,037 · "lunch (30) + chocolate (20) + tea (30) + team dinner (957)"
```

That's a day-total-with-notes, **not** four purchase rows. Useful, but be honest in the UI — present the description as a raw note, don't render it as if it were structured line items. New transactions captured going forward *can* be finer-grained (populate `merchant`/`subcategory` at entry time), which is the clean on-ramp to Tier 2 later.

---

## 3. Endpoint + contract

### `GET /api/transactions?month=YYYY-MM&category={category}` (both required)
```json
{
  "month": "2026-06",
  "category": "Eat Out/Order",
  "currency": "INR",
  "total": 9120.00,
  "count": 8,
  "items": [
    { "date": "2026-06-03", "amount": 1037.00, "txnType": "expense",
      "subcategory": null, "merchant": null,
      "description": "lunch (30) + chocolate (20) + tea (30) + team dinner (957)" }
  ]
}
```
- `total` and `count` let the panel show a header consistent with the donut **without a second call** (still no client aggregation).
- Raw numbers + `currency`; client formats `en-IN`.
- Missing/blank `month` or `category` → **400** (reuse the existing `@RestControllerAdvice`).
- Unknown category or empty month → `200` with `total: 0, count: 0, items: []` (a valid empty result, not an error).

---

## 4. Backend layering
- **Repository:** `findByMonthAndCategory(month, category)` returning `Transaction` rows (or a `TransactionDetailProjection` if you'd rather not load full entities). The existing `(category, txn_date)` index covers this filter — verify the query uses it.
- **Service:** `TransactionQueryService.transactionsFor(month, category)` — maps rows → DTOs (allow-list), computes `total`/`count`. Almost no business logic; that's expected for a detail read.
- **Controller:** thin; new method on the existing controller (or a small `TransactionController`). GET only.
- **DTO:** `TransactionView` with exactly the six allow-listed fields.

No pagination at 1,122 rows. Note (don't build): pagination becomes relevant once Tier 2 explodes one row into many line items.

---

## 5. Frontend
- **Interaction:** click a slice in `CategoryBreakdown` → open a **drawer/side panel** (not a route change) showing the transaction list for that category + selected month. Fetch on click; loading + empty states; close returns to the dashboard.
- **State:** `selectedCategory`; the panel reads the current month from existing app state.
- **Reuse:** the same panel + endpoint can later hang off a `BudgetVsActual` row (incl. Investment). Wire **Category Breakdown only** for v1 to stay focused; the budget-view entry point is a trivial reuse afterward.
- **Rendering:** header = `category · month · total · count`; list = date, amount (en-IN), description as a plain note. No itemizing of the remark.

---

## 6. Testing
- **Service/repository:** filtered read returns only the right category+month; `total`/`count` correct; Investment category returns its investment rows.
- **Contract (MockMvc):** JSON shape per §3; **assert the internal fields are absent** from the response (this is the security/clean-arch guard, not just a shape check); 400 on missing params; empty-result `200`.
- Keep the existing 33 tests green.

---

## 7. Definition of done
- [ ] `GET /api/transactions?month=&category=` live, correct against real data.
- [ ] DTO exposes only the six allow-listed fields — verified by test.
- [ ] Clicking a category in the dashboard opens a panel listing that category's rows for the month, with raw descriptions.
- [ ] Service/repository + contract tests green; existing suite untouched.
- [ ] No schema change; no write endpoints.

---

## Build note
Small, single vertical — repository → `TransactionQueryService` → endpoint → panel — same known-good pattern as the Phase 1 slices. The one thing worth doing first: confirm the endpoint JSON (especially the field allow-list) before wiring the panel, so a leak of internal columns is caught at the API, not discovered in the browser.
