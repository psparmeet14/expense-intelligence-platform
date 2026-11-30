# EIP — Data Integrity Fix: Credit-Card Settlement Reclassification

**Problem:** Card purchases are logged individually by category (`expense`) **and** the monthly card bill is logged under `Bills`. The bill settles purchases already recorded, so its amount is double-counted. Total spending and the `Bills` category are inflated.

**Goal:** Reclassify card-bill rows as `txn_type='transfer'` so they drop out of spend analytics — **without** breaking the DB↔sheet reconciliation invariant.

**Confirmed inputs:** every card purchase is logged individually (so each bill is a *pure* duplicate, minus any fees), and all card-bill entries sit under `Bills`.

---

## 1. Conceptual model (the fix in one idea)

- An **expense** is consumption — recorded at point of purchase, in its category. Payment method is irrelevant to *what* it was; the card is just an `account`.
- A **card bill payment** is a **settlement/transfer** — money moving from bank to card liability to pay for purchases *already recorded*. It is not new consumption.
- The **only** genuinely new expense inside a card bill is **interest/fees**. If present, those stay `expense` (a real finance charge); everything else is a `transfer`.

**Anti-pattern being removed:** mixing settlement events with consumption events in one expense stream. Payment-method liabilities are not spending categories.

---

## 2. Decisions made up front

| Decision | Choice | Why |
|---|---|---|
| **Reclassify, don't delete** | Set card-bill rows to `txn_type='transfer'`; keep the rows. | Reconciliation (§5) requires the DB to mirror the sheet, whose `Total Daily` *includes* the bill. Deleting breaks the mirror; changing only the *type* keeps reconciliation green while fixing analytics (every spend query filters `expense`). Data stays honest to the sheet; only meaning changes. |
| **Loader-based, not Flyway** | The reclassification runs as a step in the load pipeline, after rows are inserted. | Flyway migrations run at startup, before the manual `load.py`. A reclassify migration would no-op on a fresh volume. Loader-based reapplies on every (re)load — survives re-parses and rebuilds by construction. |
| **Curated raw_ref list, not a regex rule** | A human-reviewed list of settlement `raw_ref`s drives the reclassification. | Financial data → human-in-the-loop. `raw_ref` (`import:{YYYY-MM}:Bills:d{day}`) is deterministic and stable across re-parses, so the list stays valid. A regex on descriptions could misfire on a real bill. |
| **Stop logging the bill going forward** | Remove the card-bill entry from the sheet from now on. | Since every purchase is already logged, the bill row carries zero new information. New months are then correct at parse time with no special handling, and the curated list stays purely historical (~17 entries, done once). |

---

## 3. Part 1 — Historical cleanup (one-time)

1. **Audit report.** A small script/query dumps every `Bills` row across all months: `raw_ref, date, amount, description`, sorted by month. At ~1 bill/month this is a short, eyeball-able list — settlements stand out by amount and remark.
2. **Human marks settlements.** You copy the confirmed settlement `raw_ref`s into `data/cc_settlements.txt` (one per line). *(Low-sensitivity correction metadata — encodes month/day of a bill, not amounts or merchants. Recommend committing it for reproducibility; gitignore it if you consider bill timing sensitive.)*
3. **Reclassify step.** A `reclassify.py` (or a step folded into `load.py`) reads the list and runs:
   ```sql
   UPDATE transactions SET txn_type='transfer', updated_at=now()
   WHERE source='import' AND raw_ref = ANY(:settlement_refs) AND txn_type <> 'transfer';
   ```
   Idempotent; safe to re-run. Report how many rows changed.
4. **Interest/fees (if any).** If a bill's remark shows a fee separable from the settled amount, leave/record that portion as `expense`. If fees are baked into a single number you can't split, note it and accept a small overstatement rather than guess.

---

## 4. Part 2 — Going forward

- **Stop entering the card bill in the sheet.** Purchases are already logged; the bill is pure duplication.
- *Trade-off:* you lose an in-sheet "do my logged purchases reconcile to the card statement?" check. If you want to keep that check, the alternative is a dedicated **`Card Settlement`** head the parser maps to `transfer` — it stays in the sheet for reconciliation but never counts as spend. Only worth it if you also tag purchases with the card `account`. For minimal friction: drop the bill row and reconcile against your bank statement ad hoc.
- Because new months have no settlement row, `data/cc_settlements.txt` stays historical and finite.

---

## 5. Part 3 — App adjustments

1. **Reconciliation predicate (must-fix).** Ensure `reconcile_sql.py` sums **all `source='import'` rows regardless of `txn_type`** (expense + investment + **transfer**) against `Total Daily` — not an explicit `txn_type IN ('expense','investment')` list. Transfers are still in the sheet's total, so excluding them would false-alarm. Using `WHERE source='import'` makes this robust to the new type.
2. **Budget-vs-actual actual query.** Confirm it filters `txn_type='expense'` so reclassified settlements drop out of the `Bills` actual. (Should already, per Phase 1 spec — verify with a test.)
3. **`by-category` / `trend`.** Both filter `expense` already → transfers auto-excluded. Verify, no change expected.
4. **Reset the `Bills` budget.** The old figure was sized to swallow the card bill. After cleanup, derive the real recurring-bills figure from the now-correct `Bills` actuals (average a few clean months) and insert a **new `category_budget` row with a fresh `effective_from`** — the time-versioned table preserves history.

---

## 6. Note on Flyway (decoupled — do later, not here)

Adopting Flyway for **schema** management is still worthwhile (versioned schema, no reliance on the `docker-entrypoint-initdb.d` mount). But it is **not** the vehicle for this data reclassification, for the ordering reason above. If/when you adopt it: convert `schema.postgres.sql` → `V1__baseline.sql`, `seed_budgets.sql` → `V2__seed_budgets.sql`, drop the compose init mount, and keep **data** concerns (backfill load, settlement reclassify) in the loader. Separate schema-evolution from data-interpretation.

---

## 7. Testing
- **Reclassify idempotency:** run load+reclassify twice → second run changes 0 rows; counts stable.
- **Reconciliation still green:** after reclassification, §5 passes for every month (transfers included in the `source='import'` sum).
- **Analytics corrected (integration):** for a month with a known settlement, assert the settlement amount is **absent** from `by-category` totals and from the `Bills` budget-actual, and **present** in the raw row count (still mirrored).
- Existing 33 tests stay green.

---

## 8. Definition of done
- [x] Audit report generated; settlement `raw_ref`s confirmed into `data/cc_settlements.txt`. — 21 settlements curated
- [x] Reclassify step reclassifies exactly those rows to `transfer`; idempotent. — `backfill/reclassify.py` (21 → transfer, re-run 0)
- [x] Reconciliation predicate sums all `source='import'` rows; every month reconciles. — `reconcile_sql.py`; all 17 months pass, 0 mismatches
- [x] `Bills` actual and total spend drop to correct figures (settlements excluded from spend views). — every settlement removed from spend
- [x] `Bills` budget reset with a new `effective_from`. — old budget closed 2026-06-30; recurring-bills budget from 2026-07-01
- [x] Going-forward process change noted in README (stop logging the card bill). — `db/README.md`
- [x] Tests above green; existing suite untouched. — 48 tests green (2 new reclassify integration tests)
