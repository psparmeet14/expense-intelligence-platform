# Local database (Phase 0)

Local Postgres for the data foundation, managed by the root `docker-compose.yml`.
Data lives in the named volume `eip-pgdata` and survives container removal.

## Schema is owned by Flyway
The schema + reference seeds (subcategory taxonomy, category budgets) live as Flyway
migrations in `backend/src/main/resources/db/migration/` and are applied **on app boot**
(`V1` baseline → `V2` AI columns → repeatable `R__` seeds). The compose file no longer
mounts init scripts. Transactions never come from Flyway: past months come from the **loader**
(`load.py`), new ones from the app.

- `schema.sql` — the canonical SQL Server (T-SQL) schema, kept for historical reference.

## Up
```bash
docker compose up -d            # start empty Postgres on localhost:5433
cd backend && ./mvnw spring-boot:run   # Flyway builds the schema (baselines an existing volume at V1)
```
On a fresh volume the app boot runs all migrations; on an existing dev volume Flyway
baselines at `V1` and applies `V2`+ non-destructively. Transactions are loaded separately,
**after** the schema exists:

```bash
# from repo root, with the backfill venv
backfill/.venv/bin/python backfill/load.py "data/tidy/*.csv"
```

## Reload data
The loader is idempotent (upserts on `raw_ref`), so it's safe to re-run anytime —
a re-run inserts 0 new rows and refreshes existing ones:
```bash
backfill/.venv/bin/python backfill/load.py "data/tidy/*.csv"
```

## Stop and wipe
```bash
docker compose down             # stop, KEEP data (volume survives)
```
⚠ `docker compose down -v` deletes the volume, **and with it every expense logged in the app**. The
spreadsheet can't bring those back; only a backup can. Run `./db/restore-check.sh` first.

## Where the truth lives
**The database is the only copy of everything logged in the app**, and of your review decisions,
budgets, salary and set-asides. The spreadsheet and the correction files in `data/` can rebuild only
what was imported from them, up to the move-over ([runbook](../docs/runbooks/move-over.md)). So the
backup below isn't optional once the app is where you log. Keep the spreadsheet as history.

## Month-end close (per month, imported months only)
Until the move-over, or for a correction to an imported month. The importer refuses rows dated on or
after the first entry made in the app, in both modes, and writes nothing: those may be the same
expense again (`--allow-overlap` overrides it). Rows it imported before still reload, so a month can be
corrected.

When a month's pivot sheet is final, refresh just that month and re-run the pipeline:
```bash
# 1. update the month's tidy CSV, then reload ONLY that month (delete + re-insert):
backfill/.venv/bin/python backfill/load.py --replace-month 2026-07 data/tidy/transactions_2026-07.csv
# (a plain `load.py <file>` upsert also works and now PRESERVES enrichment on blank
#  sheet cells — use --replace-month when you've deleted/renamed rows in the sheet.)

# 2. re-apply the standing corrections + rules (idempotent):
backfill/.venv/bin/python backfill/reclassify.py
backfill/.venv/bin/python backfill/recategorize.py
backfill/.venv/bin/python backfill/apply_merchant_map.py       # curated + learned

# 3. enrich the new/refreshed rows (expense + investment only; transfers are out of scope):
cd backend && export CATEGORIZATION_CONFIDENCE_HIGH=0.80
./mvnw spring-boot:run -Dspring-boot.run.profiles=enrich       # rule-hits are free; rest -> LLM

# 3b. re-split the reloaded month (Phase 5): --replace-month deleted the parents, which
#     cascaded their items — the batch re-examines rows whose split_status is fresh (NULL):
./mvnw spring-boot:run -Dspring-boot.run.profiles=split        # sum gate decides; failures -> review

# 4. clear what's new under "To review" in the app's Activity (groups AND proposed splits), then:
backfill/.venv/bin/python backfill/reconcile_sql.py data/raw/*.csv   # MUST pass
./db/backup.sh                                                  # snapshot (incl. reviews)
```

## Backup
**Automatic:** `./db/install-backup.sh` runs `db/backup-daily.sh` every hour the Mac is awake, and
when it wakes if one was missed. One file a day, `eip-YYYY-MM-DD.dump`, refreshed each hour, so at most an hour of entries
is at risk. It's read back in full before it replaces the day's file. The newest 30 days are kept in
`backups/daily/` (gitignored) and in iCloud Drive → *Expense backups*.

- **An emptied database never replaces a good copy.** If the volume was lost, the backup stops with a
  notification until the data is restored.
- **If some entries are missing** since the last copy, that copy stays too, as
  `eip-YYYY-MM-DD-before-HHMMSS.dump` (the newest 30). Deleting an entry in the app does this as well.

- `backups/daily/backup.log` says what each run did. With the database off it skips quietly; any
  other failure shows a Mac notification, once a day.
- **If the last good copy is more than three days old,** the weekly check-in and the month's wrap-up on
  Home say so.
- `./db/restore-check.sh` restores the newest iCloud copy into a scratch database, compares it with
  the live one, and removes the scratch database. Run it now and then.
- `./db/install-backup.sh remove` stops it. Run the installer again after moving this folder.

**By hand,** before anything risky: `./db/backup.sh` → `backups/eip-<ts>.sql`, the latest 14 kept.

## Restore
From a daily copy, on this Mac or a new one. If entries went missing during the day, use the
`-before-` copy from just before that. Stop the API first. The current database is renamed,
not deleted, so this can be undone.

```bash
docker compose up -d
docker exec eip-pg psql -U postgres -c "CREATE DATABASE eip_restored"
docker exec -i eip-pg pg_restore -U postgres -d eip_restored --exit-on-error \
  < "$HOME/Library/Mobile Documents/com~apple~CloudDocs/Expense backups/eip-YYYY-MM-DD.dump"
docker exec eip-pg psql -U postgres -c "ALTER DATABASE eip RENAME TO eip_before_restore" \
  -c "ALTER DATABASE eip_restored RENAME TO eip"
```

Start the API and look around; drop `eip_before_restore` when you're satisfied. A hand-made `.sql`
copy goes in the same way, with `psql -U postgres -d eip_restored < backups/eip-<ts>.sql` in place of
`pg_restore`.

**Rebuilding from the spreadsheet** brings back imported months only, without anything logged,
reviewed or set in the app: an empty database → app boot (Flyway builds the schema) →
`load.py "data/tidy/*.csv"` → `reclassify.py` → `recategorize.py` → `apply_merchant_map.py` →
enrich → reconcile.

- **Schema coherence:** after adding any Flyway migration, run `./db/flyway_coherence_check.sh`
  to prove a from-scratch build still matches the live baselined schema.

## Daily entry (ongoing)

**In the app.** The **+** on every screen opens the add form: tap one of your usuals, or type an
amount, what it was and a category, then **Add**. Undo stays for eight seconds. To fix or delete an
entry later, tap it in Activity. "Nothing since" on Home's banner says that a gap was real.

- It saves a row with `source='app'`, `raw_ref='app:{uuid}'` and
  `categorization_status=HUMAN_CONFIRMED`: you chose the category, so it's confirmed by definition.
  The form makes up the id, so a double tap or a retry adds the entry once.
- **The category fills itself in** from what the same words were last time, then the learned rules,
  then the AI. It's always editable, and a slow or missing AI never blocks a save. The row keeps
  where it came from: `categorization_source` = `RULE` (last time, or a rule), `LLM`, or `HUMAN`.
- The AI needs the `live` profile; the first two don't.
- **Imported entries** can change only their subcategory and what they're paid from. Their amounts
  were reconciled against the spreadsheet.

### In bulk: `tidy_capture.csv`

For bulk backfill of days before the app's first entry, append to a single append-only capture sheet — **not**
per-month files. The time dimension lives in the `date` column, never in a
filename or tab.

- File: `data/tidy_capture.csv` (gitignored — holds real data).
- Header (matches the columns the loader expects):
  `date,amount,currency,txn_type,category,subcategory,merchant,description,account,source`

```bash
# 1. Append one row per transaction to data/tidy_capture.csv, e.g.
#    2026-07-05,240,INR,expense,Transport,,Uber,cab to office,card,manual
# 2. Load it (idempotent — safe to re-run):
backfill/.venv/bin/python backfill/load.py data/tidy_capture.csv
# done.
```

Leave `currency`/`txn_type`/`status`/`confidence` blank to accept defaults
(`INR` / `expense` / `confirmed` / `1.00`). The historical `data/tidy/*.csv`
files are already loaded and reconciled — don't reload or edit them.

### Each expense goes in once

`source='import'` (spreadsheet → loader) and `source='app'` (the form) must never describe the
**same** expense, or it counts twice.

- **The importer enforces it:** it refuses new rows dated on or after the first entry made in the app.
  It compares dates, not amounts, so don't add an expense to a cell that's already imported if it's
  in the app too.
- **Reconciliation covers `source='import'` only.** App rows have no sheet counterpart, so
  `reconcile_sql.py` leaves them out and prints how many it skipped.
- **`--replace-month` deletes only `source='import'` rows,** so a reload never touches app entries.

### ⚠️ Do NOT log the monthly credit-card bill

Don't log the card bill, in the app or the sheet. Every purchase is
already logged individually in its own category, so the bill is a pure duplicate
that double-counts spend (data-fix-cc-settlement-spec, Part 2).

## Who can reach it
Development has no sign-in (`eip.security.enabled=false`), so the API and this database accept
connections from this computer only. Anything that leaves it needs a profile with a sign-in: `secure`
(the public demo) or `home` (the owner's own copy, [runbook](../docs/runbooks/phone.md)). Every write
is owner-only, by path, in `SecurityConfig`. The LLM key stays env-only (`OPENAI_API_KEY`): never
commit it, never put it in `application*.yml`.

## Ask — natural-language query (Phase 4)

The dashboard's **Ask** tab answers questions about your own data ("how much did I spend
on Groceries in May 2026?"). It is **tool-calling, not text-to-SQL**: the model picks from
a closed set of **seven** read-only tools that map 1:1 to the existing summary endpoints, so
every figure in an answer comes from `SummaryService`'s tested math — the model orchestrates
and phrases, it never does arithmetic and never sees SQL (it literally cannot express a write
or an unbounded scan). Tools: `list_months`, `budget_vs_actual`, `category_breakdown`,
`spending_trend`, `list_transactions`, plus (Phase 4.1) `sum_categories` (cross-category totals,
summed in Java) and `category_averages` (Phase 3.2 typical-spend).

- Needs the `live` profile (LLM). Without it, `/api/query` returns 503 and the tab says so.
- Uses a **mini-tier** model (`eip.query.model`, default `gpt-4.1-mini`) — separate from the
  nano used for categorization, since nano is weak at multi-step tool orchestration.
- Bounded: refuses advice/market questions; asks which year when a month is ambiguous; resolves
  relative dates ("last month") against the server clock; and for a cross-category total calls
  `sum_categories` rather than adding numbers itself — it declines only math no tool provides.
  Investment is not summable with consumption (422 → "tracked separately"). Each answer carries
  a "how I got this" tool trace.
- Correctness is guarded by a checked-in **golden-set eval**
  (`src/test/resources/eval/golden-queries.json`, 26 Q→figure pairs from reconciled data) —
  the same trust-but-verify discipline as the categorizer audit. It's manual (tagged `eval`,
  excluded from the normal suite): `cd backend && ./mvnw test -Dgroups=eval -Deip.excludedGroups=`
  (needs `OPENAI_API_KEY` + the live DB). Re-run after any prompt/model change; bar ≥ 18/20.

The **Overview** also has a Phase 3.2 "what a normal month costs" section — per-category
monthly average + median over complete months (`GET /api/summary/category-averages`), Investment
separated. `GET /api/summary/total` backs `sum_categories`. Both are read-only, no auth (localhost).

## Line-item splitting (Phase 5)

Multi-item description cells ("lunch (30) + tea (30)") get split into `transaction_items`
child rows (V4), each with its own amount and optional subcategory. The correctness oracle
is **arithmetic, not model confidence**: a split is auto-confirmed ONLY when the items sum
to the parent amount exactly (BigDecimal, no epsilon); anything else lands in the Review
tab's Splits section with the proposal attached. **The parent row is never mutated** — the
batch writes exactly one parent column (`split_status`), so reconciliation is untouched by
construction (items cascade-delete with their parent on `--replace-month`).

```bash
# one-shot batch (nano, temp 0). Deterministic pre-filter first: single-item shapes are
# marked NOT_SPLITTABLE for free and never reach the LLM. Counts are reported before any work.
export OPENAI_API_KEY=...
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=split \
  -Dspring-boot.run.arguments="--dry-run"     # report only
# then: no args = process new rows; --limit=N to sample; --refresh re-proposes machine
# verdicts (HUMAN_CONFIRMED and human-REJECTED splits are never touched, same rule as enrich).
```

Calibration note (deliberate deviation from the spec sketch): an out-of-taxonomy item
subcategory is optional metadata — it is NULLED before the gate rather than sent to review,
so an arithmetic-perfect split still auto-confirms (live sample: 7 of 8 review cards were
balanced splits blocked only by invented labels). Nothing invalid is ever persisted; the
review queue keeps what it's for — sums that genuinely don't add up. Analytics stay
parent-based: the drawer shows items indented under split rows, and no endpoint ever sums
parents + items together.

**Entry-time split (fast-follow).** The Add form runs the same extractor as you type
(`POST /api/split/suggest`, read-only, needs the `live` LLM): a multi-item description whose
items sum to the amount exactly gets a "Split into 2 items" one-tap offer. Accepting it
sends the items with the create; the server re-runs the exact-sum gate before persisting them
(off-balance → 422), so the parent lands `HUMAN_CONFIRMED` with its items in a single step —
no round-trip through the batch/review. Not multi-item, or doesn't balance → the banner simply
doesn't appear and the row saves plain.

## Post-load corrections (loader-based, re-runnable)

Two correction steps run **after `load.py`** on every (re)load. `load.py` upserts
the parsed rows back (settlements as `expense`, one-offs under `Bills`), so the
corrections must re-apply each time. They're idempotent and keyed on the stable
`raw_ref`, and reconciliation still holds because `raw_ref` encodes the *parsed*
category (`reconcile_sql.py` groups by it, not the corrected column).

```bash
backfill/.venv/bin/python backfill/reclassify.py     # -> txn_type='transfer'
backfill/.venv/bin/python backfill/recategorize.py   # -> corrected category
```

- **`reclassify.py`** reads `data/cc_settlements.txt` (card bill payments) and
  `data/cash_transfers.txt` (ATM/cash withdrawals) → `txn_type='transfer'`. These
  settle/move money already logged elsewhere, so they double-count spend.
- **`recategorize.py`** reads `data/recategorizations.txt` (`raw_ref = Category`)
  → moves mis-filed one-offs out of Bills (memberships → `Health/Fitness`, Apple
  Care → `Shopping & Salon`). These stay `expense`; only the category changes.

Going forward, **stop entering the card bill** in the sheet, and log memberships
under a `Health/Fitness` head — the parser's `CATEGORY_MAP` already routes it. The
curated lists are historical and finite.

## Phase 2: AI categorization (audit + enrich)

Two Spring-profile batch jobs in `backend/` (Java, not Python). Both need
`OPENAI_API_KEY` in the environment (env-only, never committed) and run **after**
`load.py` + the reclassify/recategorize corrections, so they see the final categories.

**Schema.** The `categorization_source/confidence/status` columns and the
`category_subcategory` taxonomy table are the Flyway `V2` migration + `R__` seed
(`backend/src/main/resources/db/migration/`), applied automatically on the next app boot —
no hand-applied SQL.

**`audit`** — read-only. Runs the model blind over labelled expense rows and reports
top-level accuracy vs. the human category (the trust gate). Writes nothing to the DB;
the report lands in `backend/reports/` (gitignored — raw descriptions).
```bash
cd backend && ./mvnw spring-boot:run -Dspring-boot.run.profiles=audit [-Dspring-boot.run.arguments="--limit=25"]
```

**`enrich`** — fills `merchant` + `subcategory` (rule-first via `merchant_map`, LLM
fallback), gating low-confidence/invalid output to `pending_review`. Never changes the
trusted top-level category. Idempotent: default run touches only rows not yet
categorized or `pending_review`; `--refresh` re-runs all; `--limit=N` samples. Needs the
audit-sourced confidence threshold (`CATEGORIZATION_CONFIDENCE_HIGH`, no default).
```bash
cd backend && export CATEGORIZATION_CONFIDENCE_HIGH=0.80   # from the audit's confidence-bucket table
./mvnw spring-boot:run -Dspring-boot.run.profiles=enrich [-Dspring-boot.run.arguments="--limit=30"]
```

**Reconciliation stays green** — enrich only writes `merchant`/`subcategory`/
`categorization_*`, never `amount`/`txn_type`/`category`/`raw_ref`, so the reconciliation
gate is unaffected by construction. Confirm after a run:
```bash
backfill/.venv/bin/python backfill/reconcile_sql.py data/raw/*.csv   # must still PASS
```

**Review.** **To review**, at the top of Activity, lists every `pending_review` entry, grouped by
category and suggested subcategory:

| In the app | Endpoint | What the entry becomes |
|---|---|---|
| **Looks right**, or another subcategory for a name or the group | `POST /api/review/choose` | `HUMAN_CONFIRMED`, source `HUMAN` |
| **Accept all suggestions** | `POST /api/review/accept` | `AUTO_CONFIRMED`; source `LLM` and its confidence stay |

Both name the versions that were on screen. An entry that changed since, or isn't waiting any more, is
left alone and the others are saved. A subcategory has to belong to the entry's category (422). Nothing
else can change here, so reconciliation is unaffected. `HUMAN_CONFIRMED` entries are never touched by
enrich, not even with `--refresh`. That option does redo the accepted ones.

Two rule-layer paths, one principle: **backfill corrections = files** (curated
`data/merchant_map.txt`, applied pre-runtime via `apply_merchant_map.py`, match-only
patterns); **learned rules = table** (from the one-by-one reviews before Phase 13.4, carry the
canonical merchant name and survive deployment). Reviewing in groups teaches no new ones: "same as
last time" does that job for exact words, and a rule would come from a merchant nobody saw.

**Learned-rule export (Phase 2.5).** The table is the source of truth, but it lives in
the Docker volume. They're exported to a committed file, to re-apply on any rebuild:
```bash
backfill/.venv/bin/python backfill/export_merchant_map.py   # -> data/merchant_map_learned.txt (eyeball, commit)
```
Full rebuild order after `down -v`: app boot (Flyway) → `load.py` → `reclassify.py` →
`recategorize.py` → `apply_merchant_map.py` (applies curated + learned) → enrich.

Reviewing is owner-only wherever there's a sign-in (see "Who can reach it").

### How manual rows stay unique (raw_ref)
The loader needs a stable key per row so re-running upserts instead of
duplicating. Manual rows have no import/email origin, so the loader **derives**
one deterministically:

```
manual:{date}:{category}:{10-hex-char sha256 of amount|description|merchant|account}
```

Because it's a content hash, re-loading regenerates the identical key → 0 new
rows on a second run. **Trade-off:** two truly identical rows (same date,
category, amount, description, merchant, account) hash to the same key and
collapse into one. If you genuinely have two identical transactions, make them
distinct in `description` (e.g. `cab (200) #2`). `raw_ref` and `dedup_key`
columns are optional in the sheet — omit them and the loader fills them in.

## Schema changes go through Flyway
Add a new `V<n>__<name>.sql` (or edit an `R__` seed) under
`backend/src/main/resources/db/migration/` and boot the app — Flyway applies it in order
and records it in `flyway_schema_history`. Never edit an already-applied `V` migration
(Flyway checks its checksum); write a new one. Reference-data seeds are `R__` repeatables
(re-run when their checksum changes; keep them idempotent with `ON CONFLICT DO NOTHING`).
`docker compose down -v` wipes the volume, and the next boot rebuilds the whole schema
from `V1`, empty: see *Stop and wipe* above.
