# Expense Intelligence Platform — Phase 0: Data Foundation Spec

**Goal:** Establish a tidy (one-row-per-transaction) store as the system of record, and backfill ~12+ months of history from the existing pivoted Google Sheets into it — verified against the sheet's own totals.

**Out of scope for Phase 0:** dashboard, email ingestion, categorization AI, forecasts, advisor. (Those build on top of this.)

---

## 0. Data flow & sync (the mental model)

Three stores, and data flows in **one direction only — Sheets → Database. Never the reverse.** That single rule eliminates bidirectional-sync complexity.

```
Old pivoted sheets  ─┐
                     ├──►  DATABASE  (system of record)
New tidy sheet      ─┘
```

| Store | Role | Lifecycle |
|---|---|---|
| **Old pivoted sheets** | Frozen history | Read **once** by the backfill, then never touched |
| **New tidy sheet** | Manual entry front-door | Used only until the app has its own entry form (Phase 1+), then retired |
| **Database** | Single source of truth | Everything flows in; nothing flows back out to a sheet |

### The tidy sheet
- Not "the schema" — just a tidy-shaped input buffer with a header row matching the table columns (`date, amount, category, …`).
- Create it once (by hand, or via the Sheets API). Switch daily entry to it, then **freeze the old pivoted sheet**. Never run both capture formats in parallel.

### The loader (ongoing Sheets → DB sync)
A small, deliberately boring script, re-runnable on demand / nightly cron / n8n:
- **One-directional**: reads the tidy sheet, writes to the DB.
- **Idempotent**: each row has a stable key (`raw_ref` / `dedup_key`); rows already in the DB are skipped, only new ones inserted. Re-run anytime safely.
- **Corrections**: upsert on the key so sheet edits propagate. Simplest discipline: keep the tidy sheet append-only; make corrections in the app once Phase 1 exists.
- No real-time sync. You (or a schedule) run the loader; new rows flow in. One-way + keyed ⇒ no conflict resolution.

### What needs which Google API
- **Sheets API** — programmatic read/write of sheets. Needed for the loader and (later) n8n appends. *Optional for Phase 0*: the backfill can just read CSVs exported via File → Download → CSV.
- **Gmail API** — read debit-alert emails. **Phase 2 only.** Phase 0 does not touch Gmail or n8n.

> **Endgame:** once the app has its own entry form, it writes straight to the DB and the tidy-sheet bridge is retired. The sheet exists only because there's no UI yet.

---

## 1. Target schema (SQL Server T-SQL)

> Portable: for Postgres swap `UNIQUEIDENTIFIER`→`UUID`, `NVARCHAR`→`TEXT`, `DATETIME2`→`TIMESTAMPTZ`, `NEWID()`/`SYSUTCDATETIME()`→`gen_random_uuid()`/`now()`.

```sql
CREATE TABLE transactions (
    txn_id        UNIQUEIDENTIFIER NOT NULL DEFAULT NEWID(),
    txn_date      DATE             NOT NULL,
    amount        DECIMAL(12,2)    NOT NULL,            -- magnitude, always positive
    currency      CHAR(3)          NOT NULL DEFAULT 'INR',
    txn_type      VARCHAR(12)      NOT NULL DEFAULT 'expense', -- expense|income|investment|transfer
    category      VARCHAR(40)      NOT NULL,
    subcategory   VARCHAR(40)      NULL,
    merchant      NVARCHAR(120)    NULL,
    description   NVARCHAR(500)    NULL,                -- the original remark text
    account       VARCHAR(40)      NULL,               -- card/UPI/cash (mostly null on backfill)
    source        VARCHAR(12)      NOT NULL,            -- manual|email|import
    status        VARCHAR(16)      NOT NULL DEFAULT 'confirmed', -- confirmed|pending_review
    confidence    DECIMAL(3,2)     NOT NULL DEFAULT 1.00,
    raw_ref       VARCHAR(200)     NULL,               -- origin pointer (import path / gmail id)
    dedup_key     VARCHAR(64)      NULL,               -- hash(amount|date|merchant|account)
    created_at    DATETIME2        NOT NULL DEFAULT SYSUTCDATETIME(),
    updated_at    DATETIME2        NOT NULL DEFAULT SYSUTCDATETIME(),
    CONSTRAINT pk_transactions PRIMARY KEY (txn_id),
    CONSTRAINT uq_transactions_rawref UNIQUE (raw_ref) -- makes the backfill re-runnable
);
CREATE INDEX ix_txn_date     ON transactions (txn_date);
CREATE INDEX ix_txn_category ON transactions (category, txn_date);
CREATE INDEX ix_txn_dedup    ON transactions (dedup_key);

CREATE TABLE category_budget (
    category        VARCHAR(40)   NOT NULL,
    monthly_budget  DECIMAL(12,2) NOT NULL,
    currency        CHAR(3)       NOT NULL DEFAULT 'INR',
    effective_from  DATE          NOT NULL,
    effective_to    DATE          NULL,                -- NULL = currently active
    CONSTRAINT pk_category_budget PRIMARY KEY (category, effective_from)
);

-- Forward-looking (Phase 2 categorization). Defined now so the schema stays coherent.
CREATE TABLE merchant_map (
    merchant_pattern VARCHAR(120) NOT NULL,            -- exact or LIKE pattern
    category         VARCHAR(40)  NOT NULL,
    subcategory      VARCHAR(40)  NULL,
    CONSTRAINT pk_merchant_map PRIMARY KEY (merchant_pattern)
);
```

### Design notes
- **Amount is always positive**; direction lives in `txn_type`. This keeps aggregation simple and lets `investment` be separated from consumption (critical for savings-rate in the advisor later).
- **`raw_ref` is unique** so re-running the backfill upserts instead of duplicating. You *will* run it more than once.
- **`status` + `confidence`** are unused in Phase 0 (everything = `confirmed`/`1.00`) but exist now so the Phase 2 email review queue needs no migration.

---

## 2. Canonical categories

Derived from your sheet heads, normalized:

`Utilities` · `Transport` · `Groceries` · `Eat Out/Order` · `Shopping & Salon` · `Bills` · `Home` · `Rent` · `Investment` · `Miscellaneous` · `Income`

### Seed budgets (from the `~Xk` hints in the sheet)
| Category | Monthly budget |
|---|---|
| Miscellaneous | 10,000 |
| Transport | 7,000 |
| Groceries | 5,000 |
| Eat Out/Order | 8,000 |
| Shopping & Salon | 15,000 |
| Bills | 30,000 |
| Investment | 23,000 |

> Utilities, Home, and Rent had no `~` hint — leave their budgets null until you set them.

---

## 3. Backfill algorithm (the unpivot)

Each monthly tab is a grid: **categories down rows, days 1–31 across columns**, with each category split into an *amount row* and a *Remarks row*, plus a `Total Daily` row.

**Two passes. The deterministic pass is the source of truth; the LLM only ever subdivides a number it is given — it never authors a total.**

**Pass 1 — deterministic (the backbone):**
1. Export each monthly tab to CSV (Sheets API or File → Download).
2. Identify the day-number header row and the category/Remarks row pairs.
3. For every `(category, day)` cell with a numeric amount, emit one row:
   - `txn_date` = month (from tab name) + day (from column header)
   - `amount` = cell value
   - `category` = mapped canonical category
   - `description` = the paired Remarks cell text
   - `txn_type` = `investment` for Investment, else `expense`
   - `source` = `import`, `confidence` = 1.00
   - `raw_ref` = `import:{YYYY-MM}:{category}:d{day}` (deterministic ⇒ idempotent)
4. Skip the `Total Daily` row and the `~Xk` budget labels — budgets go into `category_budget`, not `transactions`.

This alone produces a complete, correct dataset at **category/day grain**.

**Backfill is Pass 1 only — fully deterministic, no LLM.** You chose category/day grain, so messy multi-item cells stay intact in `description` and are not split. The entire historical migration is plain Python with zero LLM cost or hallucination risk.

**Line-item splitting applies to *new* transactions only** (Phase 2+), not history. When you later split a cell like `lunch (30) + chocolate (20) + tea (30) + team dinner (957)` into rows, keep the guardrail: split amounts must sum to the known total, and the LLM only ever subdivides a number it's given — it never authors the total.

### Income (reconstructed separately)
Income isn't in the old sheet, so supply it as a small manual seed — one row per month per source:
- Input: a short CSV `month, source, amount` (e.g. `2025-09, Salary, 120000`).
- Load as `txn_type='income'`, `category='Income'`, `source='manual'`, `txn_date` = credit date (or month-start if unknown), `raw_ref = income:{YYYY-MM}:{source}`.
- Monthly grain is enough — income drives savings-rate, not daily analysis.
- **Excluded from the expense reconciliation in §5** (it never appears in the sheet's `Total Daily`).

---

## 4. Edge cases
- Empty cell → skip.
- Number but no remark → keep row, `description = NULL`.
- Remark text but no number → ignore (no transaction).
- Multi-item cell where parenthetical sum ≠ category total → keep Pass-1 row, log for manual review.
- `~Xk` labels → budget table only.
- Investment / non-consumption rows → `txn_type = investment`.
- Currency = `INR` throughout.

---

## 5. Reconciliation (don't trust the migration without this)
After loading, run two checks and require **zero un-triaged mismatches**:
1. `SUM(amount) GROUP BY month, day` (expense rows) == sheet's `Total Daily` per column.
2. `SUM(amount) GROUP BY month, category` == per-category sum in the sheet.

Any mismatch = a parsing bug, not a rounding quirk. Fix before moving on.

---

## 6. Tooling
- **Backfill script: Python + pandas** (not Java). `pandas.melt` is purpose-built for unpivoting, and the messy-cell parsing + optional LLM calls are trivial there. It's a throwaway one-off — use the right tool, don't drag it into the product codebase.
- **Product code stays Java/Spring Boot** (Phase 1 onward).
- **Pipeline:** parse → write a *tidy CSV* → eyeball it → load to DB. Do not write straight to the table on the first run.

---

## 7. Definition of done
- [ ] `transactions`, `category_budget`, `merchant_map` created.
- [ ] Backfill script runs **idempotently** (second run = zero new rows).
- [ ] All available months loaded.
- [ ] Reconciliation checks pass (0 un-triaged mismatches).
- [ ] Budgets seeded.
- [ ] Income seed loaded (`txn_type='income'`), excluded from expense reconciliation.
- [ ] 20 random rows hand-checked against the sheet.
