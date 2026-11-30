# Phase 5 — Tier-2 Line-Item Splitting ("lunch (30) + tea (30)")

_Depends on: enrich pipeline + review plumbing (Task 3). Runs batch-first, same discipline as categorization._

---

## Objective

Split multi-item description cells into structured line items, each with its own amount and subcategory — **validated by arithmetic**: the items must sum exactly to the parent row's amount, or the split lands in review. This deepens granularity for every downstream feature (better subcategory signal, honest item-level analytics) without ever touching the parent row's financial fields.

## Why this is an unusually safe LLM task

Extraction here has a **deterministic correctness oracle**: `SUM(items.amount) == parent.amount` (BigDecimal, exact). Categorization had no ground truth for subcategories; splitting has hard arithmetic. The model can hallucinate an item, but it cannot hallucinate one *and* still balance — most failure modes are machine-detectable. That gate, not model confidence, is the validator (the audit already proved confidence is uncalibrated — don't reuse it as a gate here; use it as metadata only).

## Hard invariants

1. **The parent row is never mutated.** No changes to `amount`, `category`, `txn_type`, `raw_ref`, description. Items are a child table. Reconciliation (parent-based) is untouched by construction.
2. **Exact-sum gate:** items must sum to the parent amount exactly. Off by anything → no items persisted as confirmed; whole split → `PENDING_REVIEW` with the proposed items attached.
3. **Item subcategories obey the parent's category taxonomy** (children of the parent's category only) — same `SubcategoryCatalog` validation as enrich.
4. **Analytics default to parent rows.** Item-level views are additive/opt-in; the parent remains the single source of financial truth. No summary endpoint may double-count by summing parents + items.

## Schema (Flyway V5)

```sql
CREATE TABLE transaction_items (
  id              BIGSERIAL PRIMARY KEY,
  transaction_id  BIGINT NOT NULL REFERENCES transactions(id) ON DELETE CASCADE,
  label           TEXT NOT NULL,            -- "lunch"
  amount          NUMERIC(12,2) NOT NULL CHECK (amount > 0),
  subcategory     TEXT,                     -- validated in service against parent's category
  source          TEXT NOT NULL,            -- LLM | HUMAN
  status          TEXT NOT NULL             -- AUTO_CONFIRMED | PENDING_REVIEW | REJECTED
);
ALTER TABLE transactions ADD COLUMN split_status TEXT; -- NULL | AUTO_CONFIRMED | PENDING_REVIEW | NOT_SPLITTABLE
```

## Pipeline (batch-first, then wire into review)

1. **Pre-filter deterministically** — regex for multi-item shapes (`+` separators, multiple `(number)` groups, comma-lists with amounts). Only matching rows go to the LLM; single-item rows get `split_status=NOT_SPLITTABLE` free. Expect a minority of the 1,100 rows — report the count before running.
2. **LLM extraction** (nano, temp 0, structured output): `[{label, amount, subcategory?}]` from description, parent category + valid children injected.
3. **Validate:** exact sum (invariant 2) + subcategory validity (invariant 3). Pass → items `AUTO_CONFIRMED`, parent `split_status=AUTO_CONFIRMED`. Fail → items persisted as `PENDING_REVIEW` proposals, parent flagged.
4. **Review reuse:** extend the Task 3 review queue with a split-review card — editable item rows with a live remaining-balance indicator (must hit zero to confirm). Confirm → `HUMAN` source. Same invariant: category untouched, only items edited.
5. Idempotent: keyed on transaction_id + `split_status IS NULL`; `--refresh` re-proposes non-human splits only (`HUMAN` splits survive, same rule as `HUMAN_CONFIRMED`).

## Analytics (v1: minimal)

- Drill-down drawer: parent rows that are split show their items indented beneath (read-only presentation of existing data — the honest first payoff).
- Item-level aggregation endpoints deferred until there's enough split data to be meaningful. Ship the drawer, defer the charts.

## Testing

- Sum-gate: exhaustive — exact pass, off-by-0.01 fail, single item == amount, empty extraction, duplicate labels ok.
- Pre-filter regex: corpus test against a sample of real description shapes (build the fixture from actual data patterns, committed with amounts genericized).
- Service: parent-immutability guard; subcategory validation; `HUMAN` split survival on refresh.
- Integration: split → drawer shows items; reconciliation passes unchanged (it must, by construction — assert anyway).
- No live API in CI (pattern unchanged).

## Acceptance

- [ ] Pre-filter reports candidate count; batch run splits candidates; exact-sum gate enforced (proven by tests + a live off-by-one attempt).
- [ ] Parent rows byte-identical on financial fields after the full batch (checksum, same as the audit's no-mutation check).
- [ ] Review card confirms/edits splits with the zero-balance rule.
- [ ] `HUMAN` splits survive `--refresh`.
- [ ] Drill-down renders items under split parents; no endpoint double-counts.
- [ ] Reconciliation unchanged.

## Deliberately out

- Splitting app-entered rows live at entry time (fast-follow: run the same extractor on form submit, show proposed items for one-tap confirm — trivial once this pipeline exists).
- Item-level budgets/trends. Wait for data volume.
