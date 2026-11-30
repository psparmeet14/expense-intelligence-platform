# Phase 4.1 — NL Query Aggregation Addendum (sum_categories + averages tool)

_Small addendum to Phase 4. Closes the two most likely real-usage misses found in verification: cross-category totals (currently a correct-but-unhelpful decline) and average-spend questions (endpoint exists from 3.2, tool not registered)._

---

## Objective

1. **`sum_categories`** — a server-side aggregation so "combined total of Groceries and Transport in May?" gets an answer instead of a decline. The no-LLM-arithmetic rule stays fully intact: the sum is computed in `SummaryService`; the model still only relays numbers that appear verbatim in a tool result.
2. **Register `category_averages`** as an NL tool over the existing Phase 3.2 endpoint (its acceptance criteria already called for this).
3. **Extend the golden set** to cover both, including the exact question that declined in Phase 4 verification.

## Part 1 — sum_categories

### Endpoint (keep the 1:1 tool↔endpoint principle)

**`GET /api/summary/total?categories=Groceries,Transport&month=2026-05`**
or **`?categories=...&from=2025-07&to=2026-06`** (exactly one of `month` | `from`+`to`)

```json
{
  "scope": { "month": "2026-05" },              // or {"from":..,"to":..}
  "txnType": "expense",
  "breakdown": [
    { "category": "Groceries", "total": 3450.00 },
    { "category": "Transport", "total": 9800.00 }
  ],
  "grandTotal": 13250.00
}
```

- **Breakdown + grandTotal both returned** — the model can cite parts and whole, all verbatim from the tool.
- **`txn_type='expense'` only.** Investment is not summable with consumption — "Groceries + Investment total" is a category error, not a query. If `Investment` appears in `categories` → 422 with a message the model can relay ("Investment is tracked separately; ask for it on its own"). Transfers excluded always.
- Validation: categories ⊆ the 11 (else 422 naming the bad one), ≥1 category (a single category is allowed — harmless, and saves the model a tool-selection edge case), months within the known range (validate against the months list).
- Math: SQL per-category SUM over the scope (projection); Java composes breakdown + grandTotal. BigDecimal. No business logic in SQL beyond SUM — house pattern.

### Tool registration

`sum_categories(categories[], month?, from?, to?)` added to the closed tool set (now 7 with averages). Description must steer the model: *"Use for totals across one or more categories. Never compute sums yourself."* Update the system prompt's decline guidance — cross-category totals are now answerable, so the old decline path applies only to genuinely unsupported math (e.g. "median transaction," ratios not provided).

## Part 2 — category_averages tool

- `category_averages()` (no params, per the 3.2 endpoint) registered as a tool. Description: *"Monthly average and median spend per category over trailing-12 and all-time windows of complete months. Use for 'average/typical/normal spend' questions."*
- The model must relay the endpoint's honesty features when relevant: window used, partial-month exclusion, and prefer avg12 as headline (the tool result contains all of it — no new logic).

## Golden set additions (regression net grows from real misses)

Add ≥6 cases, including verbatim the one that declined in Phase 4 verification:

1. "What's the combined total of Groceries and Transport in May 2026?" → breakdown + grand total.
2. "How much did I spend on Eat Out and Shopping together last month?" → resolves relative month, sums.
3. "Total Groceries from July 2025 to June 2026?" → range form.
4. "What's my average monthly grocery spend?" → avg12 from category_averages.
5. "What do I typically spend on Transport?" → averages tool, cites window.
6. "Combined total of Groceries and Investment in May?" → relays the tracked-separately message (not a fabricated sum, not a hard refusal).

Re-run the full set (now 26+); the original 20 must stay green — that's the point of the net.

## Testing

- `SummaryService` unit: single month vs range, single category, unknown category 422, Investment 422, empty result months (0.00, not error), BigDecimal exactness (golden-number style: hand-compute one pair from known data).
- MockMvc contract: both param forms, mutual exclusivity (`month` with `from` → 400).
- Tool layer: param validation errors surface as structured, model-recoverable messages (same pattern as Phase 4's tools).
- Eval: full golden set green, tagged `eval`, out of CI as before.

## Acceptance

- [ ] `/api/summary/total` live with both scope forms; Investment/unknown categories rejected as specced.
- [ ] Both tools registered (closed set = 7); system prompt decline-guidance updated.
- [ ] The Phase 4 verification question ("combined total of Groceries and Transport?") now answers with breakdown + total — live browser check.
- [ ] "Average grocery spend?" answers from the averages tool — live browser check.
- [ ] Golden set ≥26, all green including the original 20.
- [ ] No arithmetic in the LLM: spot-check the tool trace shows grandTotal came from the tool result.
