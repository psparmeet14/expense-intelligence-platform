# Phase 3 — In-App Entry Form + Live Categorization (suggest-only)

_Precondition: Flyway baseline coherence verified (fresh-volume diff == live schema). Do not stack V4+ on an unverified baseline._
_Depends on: Task 3 write plumbing (validation, @Version, invariants), enrich pipeline, audit findings (per-category readiness)._

---

## Objective

Add the first **create** path: an in-app entry form writing directly to the DB (`POST /api/transactions`), with **live, suggest-only** AI categorization wired onto it. This begins retiring the sheet→loader bridge: the app becomes the primary capture front-door.

## Why suggest-only (the audit made this decision)

Blind audit: 74.21% top-level accuracy, per-category spread (Transport 92% F1 … Bills 11%). Auto-committing a category at entry time would be wrong ~1 in 4 times overall. But at entry time **the human is already present** — so a suggestion costs them one glance/tap, and a wrong suggestion costs one correction. Suggest-only converts the model's 74% into pure time-saving with zero data risk.

**Per-category behavior (from the audit, config-driven):**
- Strong (Transport, Eat Out/Order, Groceries, Shopping & Salon): **pre-select** the predicted category, user confirms by not changing it.
- Weak (Bills, Miscellaneous, Utilities-boundary): show ranked suggestions, **no pre-selection** — force an explicit choice.
- The strong/weak sets live in config, updatable from future audits without code change.

---

## Hard invariants (these are the spec)

1. **`--replace-month` must never delete app-created rows.** Today it delete-and-reloads the current month. Scope its DELETE to `source='import'`. Without this, the loader silently destroys app entries on the next sheet sync. Test this explicitly.
2. **Reconciliation is scoped to `source='import'`.** App rows have no sheet counterpart; including them breaks the gate by definition. Update `reconcile_sql.py` to filter `source='import'` and state in its output that app rows are excluded. The invariant is unchanged for imported data — sheet ↔ DB must still match exactly.
3. **LLM failure never blocks a save.** Suggestion is an enhancement; the form must submit with a manually chosen category if the suggest call fails/times out (800ms budget, then degrade silently).
4. **Amount > 0 always; direction via `txn_type`** — same as the loader contract. BigDecimal end-to-end.

---

## Schema (Flyway V4)

```sql
-- raw_ref scheme for app rows: 'app:' || uuid  (loader scheme untouched)
-- source: existing column gains value 'app' (import | app)
-- no new tables; transactions already has everything (version from V3)
```
`raw_ref` stays NOT NULL + unique: app rows use `app:{uuid}` — never collides with `import:{...}`, and reconciliation's raw_ref parsing simply ignores the app prefix (invariant 2).

## API

**`POST /api/transactions`**
```
Body: { date, amount, txnType, category, subcategory?, merchant?, description }
201 -> created projection (id, version=0, source='app', raw_ref='app:{uuid}')
422 -> invalid category / subcategory not a valid child / amount <= 0 / future-date beyond today
```
- Server re-validates everything the UI enforces (category ∈ 11, subcategory ∈ children, positive amount). UI validation is UX, server validation is the contract.
- `categorization_status`: if the user accepted the AI suggestion unchanged → `HUMAN_CONFIRMED`, `source=LLM→HUMAN` provenance recorded; manual choice → `HUMAN_CONFIRMED`, `source=HUMAN`. (User-entered rows are human-confirmed by definition — they chose the category.)

**`POST /api/categorization/suggest`** (live suggest)
```
Body: { description, amount?, date? }
200 -> { suggestions: [ {category, subcategory?, confidence} ... ranked, max 3 ], source: RULE|LLM }
       rule-first: merchant/description-rule hit -> single RULE suggestion, no LLM call
504/timeout -> UI degrades to manual (no error surfaced)
```
- Same pipeline order as batch: rules → LLM on miss. Temperature 0, closed set, ~800ms client timeout, debounced (fire on description blur or 600ms idle, not per keystroke).
- **Read-only endpoint — it never writes.** The write happens only via POST /api/transactions with the human's final choice.

## Frontend

- **Add Transaction** form (nav next to Overview/Review): date (default today), amount, description, txn_type (default expense), category + subcategory selects (children filtered), optional merchant.
- Suggest flow: on description entry → call suggest → strong-category hit pre-selects; otherwise render ranked chips the user taps. Always editable. Show a subtle "suggested" marker so the user knows what the AI chose vs what they chose.
- On 201: toast + reset form (rapid multi-entry is the primary use), optimistic append to current-month views.

## Transition policy (document in db/README.md)

- App = primary capture from go-live. The tidy capture sheet becomes fallback-only.
- **Do not double-log**: a row entered in the app must not also be entered in the sheet (duplicate — nothing dedupes across sources by design).
- Historical months stay loader-owned and frozen. The current month becomes mixed-source; invariants 1–2 make that safe.

## Testing

- Contract: POST happy path, all 422 paths, suggest timeout degrade.
- **Invariant tests (the important ones):** `--replace-month` on a mixed-source month deletes/reloads only import rows, app rows survive byte-identical; reconciliation on a mixed month passes on import scope and reports app rows excluded.
- Service: accepted-suggestion vs manual-choice provenance; suggest is rule-first (LLM forbidden on rule hit — reuse the Task 3 IT pattern).
- E2E through the real browser (the CORS lesson): full form submit + suggest roundtrip. Verify CORS allows POST.

## Acceptance

- [ ] Form live; entry → 201 → visible in dashboard views for current month.
- [ ] Suggest pre-selects only strong categories (config), ranked chips otherwise, degrades silently on LLM failure.
- [ ] `--replace-month` proven non-destructive to app rows (test + one live verification).
- [ ] Reconciliation import-scoped, passing, with explicit app-row exclusion note.
- [ ] All server-side validation paths tested; no framework imports in domain.
- [ ] Auth pre-deploy gate re-recorded (now two mutable endpoints + a create).
