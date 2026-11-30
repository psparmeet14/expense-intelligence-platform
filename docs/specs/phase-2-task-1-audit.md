# Phase 2 · Task 1 — Blind Categorization Audit (read-only)

_Companion to `phase-2-ai-categorization.md`. This is the first Claude Code task. Execute this slice fully before the `enrich` slice._

---

## Objective

Wire the Spring AI OpenAI layer and run the model **blind** (category hidden) over the existing labelled expense rows, then emit an accuracy report comparing predicted vs. human categories. This produces the number that gates every later AI feature — **without writing anything to the database.**

## Why this is the correct first task

- **Zero schema change.** Audit reads existing rows and writes only a report file. **No new columns, no Flyway yet** — Flyway adoption is deferred to the `enrich` task, which actually needs columns.
- **No DB writes, fully reversible.** The only artifact is `reports/audit-*.md|csv`; delete it and nothing changed. Lowest-risk way to stand up the AI plumbing.
- **It de-risks `enrich`.** If category accuracy is weak on some categories, you learn it from a read-only report and fix the prompt/rules *before* any row is written.

---

## Scope

**In:**
1. Spring AI OpenAI dependency + config (shared plumbing for all of Phase 2).
2. `Categorizer` port + `SpringAiCategorizer` adapter — **audit path only** (predict category from description).
3. An audit runner (one-shot CLI job) over `txn_type='expense'` rows.
4. Pure `AuditMetrics` (accuracy, per-category precision/recall, confusion matrix, accuracy-by-confidence-bucket).
5. `AuditReportWriter` → markdown + CSV under `reports/`.
6. Tests: pure metrics, adapter mapping (mocked `ChatClient`), service audit path (stubbed port). No live API in CI.

**Out (this task):** any write to `transactions`; `merchant`/`subcategory`/`status` columns; Flyway; `merchant_map` mutation; the `enrich` prompt path; any UI.

**Row scope:** audit `txn_type='expense'` only (~1,076 rows) — the meaningful merchant-categorization surface. `investment`/`transfer` are separable by type, not by AI, so they're excluded from the accuracy measure (state this in the report header).

---

## Contracts

**Dependencies** (`pom.xml`): import `spring-ai-bom` (latest **stable 1.1.x**), add `spring-ai-starter-model-openai`. Stable line is on Maven Central — no milestone repo needed. Do **not** use the retired `spring-ai-openai-spring-boot-starter` name.

**Config** (`application-audit.yml`, profile-scoped so it never runs on normal boot):
```yaml
spring:
  main:
    web-application-type: none      # one-shot job, no server
  ai:
    openai:
      api-key: ${OPENAI_API_KEY}    # env only, never committed
      chat:
        options:
          model: gpt-4.1-nano
          temperature: 0
```

**Port** (domain layer — keep `ChatClient` out of it):
```java
public interface Categorizer {
    // Audit path: knownCategory == null -> model predicts the top-level category.
    CategorizationResult categorize(CategorizationInput input);
}

public record CategorizationInput(String description, String knownCategory) {}   // knownCategory null in audit
public record CategorizationResult(
    String category, BigDecimal confidence, String rationale) {}                  // audit reads these only
```
Implement only the `knownCategory == null` branch now; the adapter's enrich branch is a documented TODO for Task 2. Rationale for the minimal port: smallest shippable increment; the enrich fields (`merchant`, `subcategory`) have no meaning until Task 2 defines their prompt.

**Closed-set constraint:** inject the 11 categories into the prompt; instruct the model to choose exactly one. If the returned category ∉ the 11, record it as `INVALID` (should be ~0 at temperature 0, but handle it — don't silently coerce).

---

## Audit algorithm

1. Load `expense` rows (reuse the existing transaction read repository). Support `--limit N` for a cheap smoke run.
2. For each row: call `categorizer.categorize(new CategorizationInput(description, null))`. Record `(id, description, actualCategory, predictedCategory, confidence, rationale)`.
3. Feed the records to `AuditMetrics` (pure) → compute the four metric groups below.
4. `AuditReportWriter` emits `reports/audit-<yyyyMMdd-HHmm>.md` and `.csv`.
5. Sequential calls are fine at this volume; optional bounded parallelism (≤8) behind a flag if latency annoys you. Do **not** add it for cost — the full run is single-digit cents.

## Metrics (pure, exhaustively unit-tested)

- **Overall accuracy** = correct / total.
- **Per-category precision & recall** — precision = TP/(TP+FP), recall = TP/(TP+FN), per category.
- **Confusion matrix** — actual × predicted counts (this shows *which* pairs confuse, e.g. Groceries↔Eat Out).
- **Accuracy by confidence bucket** — e.g. `[0.9–1.0] · [0.7–0.9) · [0.5–0.7) · [<0.5)`. This is what you'll read to set the `HIGH` threshold later — do not hardcode a threshold in this task.

## Report format

Header: model, temperature, Spring AI version, row count, scope note (`expense` only), timestamp.
Body: overall accuracy → per-category table → confusion matrix → confidence-bucket table → **misclassified rows list** `(id, description, actual, predicted, confidence, rationale)`. The misclassified list is the most actionable section — it's your error-analysis input for the prompt/rules.

---

## Testing

- `AuditMetrics` — pure unit tests over small hand-built fixtures with known expected precision/recall/matrix values; cover the `INVALID`-prediction path and the empty/one-row edge cases.
- `SpringAiCategorizer` — mock `ChatClient`; assert the prompt includes the 11 categories and that a representative JSON response maps into `CategorizationResult`.
- Audit service path — stub `Categorizer` with canned predictions; assert records assemble correctly and metrics are invoked.
- **No live API call in the green suite.** A real-API smoke test is manual / `@Tag("live")`, excluded from CI.

---

## Acceptance criteria (definition of done)

- [ ] `spring-ai-starter-model-openai` (1.1.x) added; project builds.
- [ ] Audit runs under the `audit` profile as a one-shot job (no web server), reads API key from `OPENAI_API_KEY`.
- [ ] `--limit 50` smoke run produces a valid report; full run (~1,076 rows) produces the complete report.
- [ ] `reports/audit-*.md` + `.csv` written with all five sections.
- [ ] **No rows in `transactions` are modified; no schema change; no Flyway.** (Verify: row count + a checksum of category columns unchanged before/after.)
- [ ] All new tests green; no live-API test in the default suite.
- [ ] `Categorizer`/`CategorizationResult` live in the domain layer with no Spring AI imports; only `SpringAiCategorizer` imports `ChatClient`.

## Guardrails

- **`reports/` MUST be gitignored** — reports contain raw transaction descriptions (real financial data). Add `reports/` to `.gitignore` in this task, before the first run.
- **`OPENAI_API_KEY` is env-only.** Never in `application.yml`, never committed. Confirm `.gitignore` still covers secrets.
- **Run order:** `--limit 50` smoke → eyeball the report → then the full run. Cheaper to catch a bad prompt on 50 rows than 1,076.

---

## Runbook

```bash
export OPENAI_API_KEY=...            # not committed
# smoke
./mvnw spring-boot:run -Dspring-boot.run.profiles=audit \
  -Dspring-boot.run.arguments="--limit=50"
# full
./mvnw spring-boot:run -Dspring-boot.run.profiles=audit
# -> reports/audit-<timestamp>.md|csv  (gitignored)
```

After the full run: read the confusion matrix + confidence buckets. Those two tables decide (a) whether any category needs prompt/rule help before `enrich`, and (b) the empirical `HIGH` confidence threshold for Task 2.
