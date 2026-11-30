# Runbook — Blind Categorization Audit (Phase 2 · Task 1)

Runs the OpenAI model **blind** over the existing labelled `txn_type='expense'` rows
(the human category is withheld), then scores predicted vs. actual and writes a report.

**This job is read-only.** It only `SELECT`s expense rows and writes files under
`reports/`. It never writes to `transactions`, changes the schema, or runs Flyway.

## Prerequisites

- Postgres up (the usual `eip-pg` container).
- `OPENAI_API_KEY` in the environment. It is **env-only** — never put it in
  `application*.yml` and never commit it.

```bash
export OPENAI_API_KEY=sk-...        # your key, this shell only
```

## Run it

From `backend/`:

```bash
# Smoke test first — 25 rows, ~seconds, a few cents:
./mvnw spring-boot:run \
  -Dspring-boot.run.profiles=audit \
  -Dspring-boot.run.arguments="--limit=25"

# Full audit — all ~1,074 expense rows:
./mvnw spring-boot:run -Dspring-boot.run.profiles=audit
```

The `audit` profile starts with **no web server** (one-shot job) and re-enables only the
OpenAI **chat** model; on a normal boot all OpenAI model types are switched off, so the
app needs no key. The job logs the accuracy summary and the two output paths, then exits.

## Output

Two timestamped files under `backend/reports/` (gitignored — they contain raw
descriptions, i.e. real financial data):

- `audit-<ts>.md`  — the human report, 5 sections + header:
  1. Overall accuracy
  2. Per-category precision / recall / F1
  3. Confusion matrix
  4. Accuracy by confidence bucket
  5. Misclassified list
- `audit-<ts>.csv` — one graded row per transaction (`txn_id,description,actual,predicted,confidence,correct`).

## Prove it changed nothing

Capture the baseline **before**, and compare **after**:

```bash
docker exec eip-pg psql -U postgres -d eip -tA -c "
  SELECT 'expense_rows=' || count(*) FROM transactions WHERE txn_type='expense';
  SELECT 'category_checksum=' ||
         md5(string_agg(txn_id::text || ':' || coalesce(category,''), ',' ORDER BY txn_id))
  FROM transactions;"
```

Baseline (2026-07-06, before any run):

```
expense_rows=1074
category_checksum=187743fc15dc43cb8f013ed881c83aba
```

If the checksum matches after the audit, no category was touched.

## Notes

- Model / temperature: `gpt-4.1-nano`, `temperature: 0` (see `application-audit.yml`).
- Predictions outside the 11-category set are recorded as `INVALID`, never coerced —
  the report's "invalid (out-of-set) predictions" count and the confusion `INVALID`
  column surface them.
- CI never calls the live API: the adapter test mocks `ChatClient`, the service test
  stubs the port, and the metrics tests are pure.
