# Backlog — Bulk Import via Excel Upload (SaaS onboarding feature)

_Status: **BACKLOG — do not build yet.** Captured 2026-07 after evaluation._
_Home: `docs/backlog/`. Promote to `docs/specs/` only when a trigger fires._

## Triggers (build when ANY is true)

1. The app is being prepared for external users (SaaS/productization track goes active).
2. A real second user asks for it.
3. Public portfolio deployment needs a "try it with your own data" story.

Until then: bulk import already exists as the sheet→loader pipeline; the app's sole user's history is loaded; daily capture is the entry form. This feature is a UI wrapper whose value only materializes with users who have un-imported history.

## What it is

An upload control in/near the Add Transaction view accepting an `.xlsx`/`.csv` in a **fixed, documented template** (columns: date, amount, txn_type, category, subcategory?, merchant?, description). Template + rules shown in the UI and downloadable as a sample file. Rows are validated, imported in bulk, and flow through the existing enrich→review pipeline.

**Deliberately NOT bank-statement import.** Fixed-template-only is the v1 scope decision, made now: bank-format variance is what makes import features hellish, and a template sidesteps it. Bank-format import is a separate, bigger feature that pairs with the deferred n8n ingestion track.

## Design notes (recorded now so future-us doesn't re-derive them)

- **Provenance:** third source class `source='upload'`, `raw_ref='upload:{fileHash}:{rowNum}'` — deterministic, so re-uploading the same file is idempotent (dupes rejected/skipped, reported). Never collides with `import:`/`app:` schemes.
- **Reconciliation scope:** uploaded rows have no sheet counterpart → excluded from the reconciliation gate, same explicit-exclusion pattern as `source='app'`. `--replace-month` must not touch them (extend the existing source-scoped DELETE test).
- **Per-row error UX is most of the work.** Decision to make at build time: all-or-nothing vs partial import + downloadable error report (row, column, reason). Lean partial-import-with-report for onboarding UX; all-or-nothing is simpler and acceptable for v1.
- **Reuse, don't rebuild:** validation rules = the same server-side rules as `POST /api/transactions` (category ∈ set, subcategory ∈ children, amount > 0, BigDecimal). Parsing via Apache POI (xlsx) / existing CSV handling. Uploaded rows without category can enter as `pending_review` and use the batch enrich pipeline — the review queue is the onboarding flow, which is the nice story here.
- **Limits:** cap file size + row count (e.g. 5k rows) in v1; process synchronously with a progress response; async job queue only if real files prove slow.
- **Security:** file-type sniffing not extension trust; parse in a bounded way (POI zip-bomb guard); this endpoint is another pre-deploy auth-gated write.

## Effort estimate (at capture time)

~1.5–2 phases: endpoint + parsing + validation + idempotency (~1), error-report UX + frontend (~0.5–1). Not an afternoon; that's why it's backlogged.
