# Phase 2 · Task 3 — Review Queue + First Write Endpoint

_Companion to `phase-2-ai-categorization.md`. Third Claude Code task. Runs after `enrich` is producing `pending_review` rows._

---

## Objective

Give a human a surface to **confirm or override** the `pending_review` categorization rows `enrich` produces, and let confirmations grow the `merchant_map` rule layer. This closes the categorization human-in-the-loop — and it is **the application's first write path**, so it establishes the write plumbing (validation, immutability guards, optimistic concurrency) that the in-app entry form will reuse next.

---

## Why now

- `enrich` produces `pending_review` rows; without a review surface they rot and the AI layer never earns trust operationally.
- Every downstream feature (entry form, live categorization) needs a write path. Building it here, on a low-stakes, reversible action (edit a merchant/subcategory), is the right place to get validation, concurrency, and audit patterns right — before writes touch money.

---

## Scope

**In:**
1. Write endpoint: `PATCH /api/transactions/{id}/categorization` (confirm / override / reject).
2. `ReviewService` (application layer): applies the change, enforces invariants, transitions status/source, upserts `merchant_map`.
3. Schema (Flyway `V3`): `@Version` column for optimistic locking; new `HUMAN_CONFIRMED` status + `HUMAN` source values.
4. Rule-layer growth: on confirm, upsert the merchant→(category, subcategory) mapping into `merchant_map` **transactionally** with the review action.
5. Frontend: a **Review** view — list `pending_review` rows, inline edit, confirm/reject.
6. Tests: MockMvc contract, `ReviewService` unit, Testcontainers integration (incl. the feedback loop).

**Out (this task):** the in-app entry form; live per-transaction categorization; authentication (still deferred — see guardrails); bulk confirm (noted as a fast-follow).

---

## The two hard invariants (server-enforced, not UI-enforced)

These are the reason this task deserves a spec rather than a quick endpoint:

1. **Top-level category is immutable through this flow.** Review edits `merchant`, `subcategory`, and `status` only. The endpoint must **reject any payload that would change `category`** (400/422). The review queue must not become a backdoor to mutate trusted categories — that would break the reconciliation invariant and the "category is ground truth" assumption the whole audit rested on.
2. **A `HUMAN_CONFIRMED` row is never overwritten by `enrich`** — extend the Task 2 skip rule so `--refresh` also skips `HUMAN_CONFIRMED`. Human > model, always.

State both in the PR description; they're easy to violate silently.

---

## Contracts

**Endpoint:**
```
PATCH /api/transactions/{id}/categorization
Body: { "merchant": "...", "subcategory": "...", "action": "CONFIRM" | "REJECT", "version": <int> }
200 -> updated transaction projection
409 -> version conflict (stale edit)
422 -> subcategory not valid for the row's category / empty merchant on CONFIRM
400 -> payload attempts to change category
```

**Status / source model:**
- `CONFIRM` → `status = HUMAN_CONFIRMED`, `source = HUMAN`, confidence cleared or set to 1.0.
- `REJECT` → `status = REJECTED` (kept for audit; excluded from analytics), no merchant_map write.
- Transitions allowed only from `PENDING_REVIEW`.

**Concurrency:** JPA `@Version` on `transactions`. Client sends the version it read; mismatch → 409. Single-user today, but this is the pattern the entry form inherits — cheap to establish now, painful to retrofit.

---

## Rule-layer feedback: table, not file (a deliberate departure)

On `CONFIRM`, upsert `(merchant → category, subcategory)` into the **`merchant_map` table**, in the same transaction as the row update.

**Why not the curated-`.txt` pattern** you use for `cc_settlements` / `recategorizations`: those are *backfill-time corrections* applied before runtime by the loader. `merchant_map` is a *runtime rule store* that must work once the app is deployed (which is on your roadmap) — an API appending to a local text file doesn't survive deployment. Principled line: **backfill corrections = files (pre-runtime); runtime-learned rules = table.**

Provenance is preserved by an optional export (a `merchant_map.txt` dump regenerated from the table for git), not by making the file the write target. Flag this trade-off in review; it's a real divergence from your existing convention and worth a conscious sign-off.

**Payoff to verify:** after confirming a merchant, a subsequent `enrich` run should **rule-hit** that merchant (source=RULE, zero tokens) instead of calling the LLM. That closing loop is the point — test it explicitly (§ tests).

---

## Frontend (React + Vite, consistent with the dashboard)

- New **Review** route/view. It's a table, not a chart — no Recharts.
- Columns: date, description, predicted merchant (editable text), predicted subcategory (dropdown populated from that row's **valid children** only), confidence, rationale, actions.
- Confirm / Reject per row; optional inline edit before confirm. On success, drop the row from the list (optimistic) or refetch the queue.
- The subcategory dropdown options come from the category→children map (expose via a small `GET /api/taxonomy` or embed in the row payload) so the UI can't offer an invalid child — mirrors the server invariant.
- Reuse existing drawer/table styling; keep the thin-client discipline (no aggregation in React).

---

## Idempotency, reconciliation, security

- **Reconciliation-safe:** review touches `merchant`/`subcategory`/`status`/`version` only — never `amount`, `txn_type`, `category`, `raw_ref`. The gate still holds. Add the reconciliation check to the runbook after a review session.
- **Security (first mutable endpoint):** no auth is acceptable on localhost, but this endpoint **must be gated before any deploy** (which is on the roadmap). Minimum now: server-side validation of every field, category-immutability enforcement, and input sanitization on `merchant`. Note "add authn/authz before exposing writes" as a hard pre-deploy gate.

---

## Testing

- **MockMvc contract** — CONFIRM happy path (200 + persisted); invalid subcategory → 422; category-change attempt → 400; stale version → 409; REJECT path; CONFIRM on a non-`PENDING_REVIEW` row → 409/422.
- **`ReviewService` unit** — status/source transitions; `SubcategoryCatalog` validation; category-immutability guard; merchant_map upsert invoked on CONFIRM, not on REJECT.
- **Testcontainers integration** — confirm persists; `merchant_map` row created; **re-running `enrich` now rule-hits that merchant** (the feedback-loop assertion); `HUMAN_CONFIRMED` survives `enrich --refresh`.
- **Optimistic lock** — concurrent update simulation → second write gets 409.
- Frontend: at minimum a component test that the subcategory dropdown only offers valid children; broader FE tests optional.

## Acceptance criteria

- [ ] `PATCH /api/transactions/{id}/categorization` implements CONFIRM/REJECT with the status codes above.
- [ ] Category is immutable through the endpoint (server-enforced, tested).
- [ ] `HUMAN_CONFIRMED` rows survive `enrich --refresh`.
- [ ] Flyway `V3` adds `@Version`; optimistic conflict returns 409.
- [ ] CONFIRM upserts `merchant_map` in-transaction; a later `enrich` rule-hits it (tested).
- [ ] Review UI lists `pending_review`, offers only valid subcategories, confirm/reject works end-to-end.
- [ ] Reconciliation passes unchanged after a review session.
- [ ] Domain (`ReviewService`, invariants) has no web/JPA framework leakage per Clean Architecture.
- [ ] "Add auth before deploy" recorded as a pre-deploy gate.

## Guardrails

- Enforce category immutability and the `HUMAN_CONFIRMED` protection in the **service**, not just the UI — a UI-only guard is bypassable via the raw endpoint.
- Snapshot the dev DB before first use (first write path against real data).
- Confirm the `merchant_map`-table-vs-file trade-off decision before implementing.

## Runbook

```bash
# after enrich has produced pending_review rows
./mvnw spring-boot:run                       # app up, Flyway applies V3
# open the Review view (localhost:5173 -> /review), confirm/override rows
# verify the loop:
./mvnw spring-boot:run -Dspring-boot.run.profiles=enrich   # confirmed merchants now rule-hit
backfill/.venv/bin/python backfill/reconcile_sql.py         # must still pass
```
