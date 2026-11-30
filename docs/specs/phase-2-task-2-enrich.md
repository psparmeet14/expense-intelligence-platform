# Phase 2 · Task 2 — Enrich (merchant + subcategory) + Flyway adoption

_Companion to `phase-2-ai-categorization.md`. Second Claude Code task. **Do not start until Task 1's audit report exists** — two decisions below are set from it._

---

## Objective

Fill `merchant` and `subcategory` on expense rows using rule-first → LLM-fallback, confidence-gated so low-confidence predictions land as `pending_review` and are never auto-committed. Enrichment sits *within* the row's already-trusted top-level category and never changes it. This task also introduces **Flyway** (the schema change that triggers adoption).

---

## ⚠️ Read first — dependencies & the primary risk

1. **Blocked on Task 1 output.** Two values are set *from the audit report*, not guessed:
   - `categorization.confidence.high` ← the confidence-bucket table (pick the bucket where accuracy crosses your trust bar).
   - Prompt/rule tweaks for any category pairs the confusion matrix shows the model conflating (e.g. Groceries↔Eat Out). Leave these as config/prompt placeholders until the report is read.
2. **Primary risk = Flyway against a populated DB, not the AI.** You have 17 months of live data and schema currently created by the compose init-mount. Baselining wrong will either diverge from the live schema or attempt to recreate existing tables. See the Flyway section — this is the part to get right.

---

## Scope

**In:**
1. **Flyway adoption** — baseline the existing schema, add the AI columns + `category_subcategory` table + taxonomy seed, drop the compose schema init-mount.
2. Extend `SpringAiCategorizer` with the **enrich prompt path** (`knownCategory != null` → predict merchant + subcategory from that category's valid children).
3. `MerchantMapLookup` (rule layer over `merchant_map`) and `SubcategoryCatalog` (valid children per category, over the seed table).
4. `ConfidenceGate` policy (score + validity → status), threshold config-driven from the audit.
5. Enrich runner — idempotent, `--refresh`, `--limit`; writes `merchant`, `subcategory`, `categorization_source/confidence/status`.
6. Extend `GET /api/transactions` with a `status=` filter.

**Out (this task):** live per-transaction categorization; the review-queue **UI** and its write-back to the seed file (Task 3); Tier-2 line-item splitting; auto-mutating `merchant_map`.

**Row scope:** `txn_type='expense'`. Categories with no subcategory (Rent) get `merchant` only, `subcategory` stays null — do not force a value.

---

## Flyway adoption (the migration strategy)

**Goal: Flyway becomes the single source of schema truth; the loader stays the source of *transactional data*.** This matches the settlement spec §6 intent.

**Baseline strategy (existing DBs already have tables, no `flyway_schema_history`):**
```yaml
spring:
  flyway:
    enabled: true
    baseline-on-migrate: true
    baseline-version: 1
```
- `V1__baseline.sql` — **mirrors the current `schema.postgres.sql` exactly.** On the existing dev DB, Flyway marks it at V1 *without running it* (baseline-on-migrate); on a fresh volume it runs V1 then V2.
- `V2__ai_categorization.sql` — the new columns + `category_subcategory` table (DDL from the main spec §12).
- `R__seed_category_subcategory.sql` (repeatable) — seed the taxonomy from the Appendix. Reference/lookup seeds (this + budgets, if you want) move into Flyway; **transaction data stays in the loader.** That's the clean line.
- **Remove the schema init-mount from `docker-compose.yml`** so a fresh volume doesn't double-create the schema (Flyway now owns it).

**Pitfalls to avoid (call these out in the PR):**
- If `V1__baseline.sql` doesn't *precisely* match the live schema, the first real migration diverges. Verify by spinning a fresh volume, letting Flyway build it, and diffing against the current dev schema.
- `baseline-on-migrate` only baselines when the history table is absent. Don't run it twice against a half-migrated DB.
- Keep init scripts' *data* seeding out of Flyway V-migrations if it's transactional; only reference data belongs there.

---

## Contracts

**Adapter enrich path** (extends the Task 1 `Categorizer`):
```java
// knownCategory != null -> model returns merchant + a subcategory from allowedSubcategories only
CategorizationResult categorize(CategorizationInput input);

public record CategorizationInput(
    String description, String knownCategory, List<String> allowedSubcategories) {}
public record CategorizationResult(
    String merchant, String subcategory, BigDecimal confidence, String source, String rationale) {}
```

**Config:**
```yaml
categorization:
  confidence:
    high: ${CATEGORIZATION_CONFIDENCE_HIGH}   # set from Task 1 audit; no default hardcoded
```

**Prompt (enrich):** inject the known category and **only that category's valid subcategories**; instruct the model to pick a subcategory from that list or the category's `Other`. Extract a normalized merchant string. Temperature 0, structured record output, validate on return (§ pipeline).

---

## Enrich pipeline & status semantics

Per expense row (skip if already `AUTO_CONFIRMED` or human-confirmed, unless `--refresh`):

1. **Rule first** — `MerchantMapLookup` on the normalized description. Hit → `merchant` (+ mapped subcategory if present), `source=RULE`, `confidence=1.0`, `status=AUTO_CONFIRMED`. Zero tokens.
2. **LLM fallback on miss** — enrich call; `source=LLM`.
3. **Validate** — subcategory ∈ `SubcategoryCatalog.validFor(knownCategory)`; non-empty merchant. Invalid → force `PENDING_REVIEW`.
4. **Gate** — `confidence ≥ high` → `AUTO_CONFIRMED`, else `PENDING_REVIEW`. The prediction is still written; the status flags it for review. **Never overwrite the top-level category.**

`ConfidenceGate` is a pure function of `(confidence, isValid)` → status — exhaustively table-tested.

---

## Idempotency, ordering, reconciliation

- Keyed on `transaction.id`. Default fills only rows with null `merchant` or `status=PENDING_REVIEW`. `--refresh` re-runs all. `--limit N` for smoke runs.
- Runs **after** `load.py` + `reclassify.py` + `recategorize.py`, so it sees final corrected categories. Document in `db/README.md`.
- **Reconciliation-safe by construction:** enrich only adds `merchant`/`subcategory`/status columns; it never touches `amount`, `txn_type`, `category`, or `raw_ref` — the fields reconciliation checks. So the non-negotiable reconciliation gate still holds unchanged. State this explicitly.

---

## API change

- `GET /api/transactions?month=&category=&txnType=&status=` — add the `status` filter (reuse existing query shape). MockMvc contract test for the new param, including `status=pending_review` (the interim review-queue query until Task 3's UI).

## merchant_map feedback (human-gated, manual in this task)

- `merchant_map` is read as the rule layer. Confirmed predictions get appended to a curated `data/merchant_map.txt` and reapplied on load — same discipline as `cc_settlements.txt` / `recategorizations.txt`. The *write-back from a review UI* is Task 3; here it's the documented manual step.
- **Decision to confirm:** the existing 3 correction lists are committed (gitignored `/data/` except them). Merchant names are more identifying than settlement refs — decide whether `merchant_map.txt` follows the committed-curated convention or stays local. Flag, your call.

---

## Testing

- `ConfidenceGate` — pure, exhaustive (confidence, isValid) → status table incl. boundary at `high`.
- `SubcategoryCatalog` — valid/invalid child per category; category-with-no-subcategory (Rent) path.
- `SpringAiCategorizer` enrich path — mocked `ChatClient`; assert prompt injects only the row category's children; record maps correctly.
- `CategorizationService` — stub the port: rule-before-LLM precedence; low-confidence and invalid-subcategory → `PENDING_REVIEW`; never overwrites category; skip-vs-`--refresh` behavior.
- **Flyway** — migration test: fresh volume migrates V1→V2→R and schema matches current; baseline test asserts an existing-schema DB is marked at V1 without destructive change.
- **Idempotency** (Testcontainers) — run enrich twice on a seeded slice; second run is a no-op on `AUTO_CONFIRMED` rows.
- No live API in the green suite.

## Acceptance criteria

- [ ] Flyway owns schema: fresh `down -v` volume builds identical schema via V1/V2/R; existing DB baselines at V1 and applies V2 non-destructively; compose schema init-mount removed.
- [ ] `category_subcategory` seeded from the Appendix taxonomy.
- [ ] Enrich writes `merchant`/`subcategory`/source/confidence/status on expense rows; `--limit` smoke then full run.
- [ ] Low-confidence/invalid → `PENDING_REVIEW`; top-level `category` never modified; Rent rows get merchant only.
- [ ] `confidence.high` is config, sourced from the audit — **not** hardcoded.
- [ ] Re-run is idempotent; `--refresh` re-processes.
- [ ] Reconciliation still passes unchanged after enrich (add a check to the runbook).
- [ ] `GET /api/transactions?status=pending_review` works, contract-tested.
- [ ] Domain (`ConfidenceGate`, `SubcategoryCatalog`, ports, records) has no Spring AI / JPA imports.

## Guardrails

- **Verify the Flyway baseline against live schema before merging** (fresh-volume diff). This is the one that bites.
- **Never let enrich overwrite a human-confirmed or `AUTO_CONFIRMED` value** except under explicit `--refresh`.
- Confirm `.gitignore` covers any new local files; decide `merchant_map.txt` commit policy above.
- Back up (or snapshot) the dev volume before the first Flyway run against it.

## Runbook

```bash
# 1. migrate (Flyway runs on boot; baselines existing DB at V1, applies V2 + seed)
./mvnw spring-boot:run            # or the app's normal start
# 2. smoke enrich
./mvnw spring-boot:run -Dspring-boot.run.profiles=enrich -Dspring-boot.run.arguments="--limit=50"
# 3. eyeball pending_review rows
curl 'localhost:8080/api/transactions?status=pending_review'
# 4. full enrich
./mvnw spring-boot:run -Dspring-boot.run.profiles=enrich
# 5. re-run reconciliation — must still pass
backfill/.venv/bin/python backfill/reconcile_sql.py
```
