#!/usr/bin/env python3
"""Phase 0 loader — tidy CSV -> Postgres (spec Section 0: one-way, idempotent).

Upserts on the stable key `raw_ref` (ON CONFLICT DO UPDATE), so:
  - first run inserts every row,
  - a re-run inserts 0 new rows (sheet edits would propagate as updates).

Reports inserted vs updated counts. Insert-vs-update is detected via the
Postgres `xmax = 0` trick on the RETURNING row.

Accepts both shapes of tidy CSV:
  - historical backfill files (data/tidy/*.csv) that carry every column, and
  - the daily capture sheet (data/tidy_capture.csv) with the lean header
    `date,amount,currency,txn_type,category,subcategory,merchant,description,
    account,source` — missing columns get defaults and raw_ref/dedup_key are
    derived deterministically (see make_raw_ref / db/README.md).

Two modes:
  - DEFAULT (upsert on raw_ref): for frozen historical months and daily entries.
    Idempotent; inserts new rows, updates existing ones. Never deletes.
  - --replace-month YYYY-MM (delete-and-reload): for the in-progress current
    month. Deletes source='import' rows for that month, then inserts the parsed
    rows, in ONE transaction. Makes the DB an exact mirror of the sheet for that
    month, so a cleared cell self-heals (an upsert would leave the stale row).

Both modes refuse rows dated on or after the first entry made in the app (source='app'): from that
day the app is where expenses are logged, so such a row may be the same money again. Nothing is
written; the rows are listed. Rows imported earlier (same raw_ref) still reload, so an imported month
can be corrected. --allow-overlap loads the refused ones anyway.

Usage:
    python load.py data/tidy_capture.csv                       # daily entries
    python load.py data/tidy/transactions_2025-09.csv          # frozen month (upsert)
    python load.py data/tidy/*.csv                             # all frozen months
    python load.py --replace-month 2026-07 data/tidy/transactions_2026-07.csv
"""
from __future__ import annotations

import argparse
import csv
import glob
import hashlib
import os
import re
import sys

import psycopg

DSN = os.environ.get("EIP_DSN", "host=localhost port=5433 dbname=eip user=postgres password=eip")

COLS = [
    "txn_date", "amount", "currency", "txn_type", "category", "subcategory",
    "merchant", "description", "account", "source", "status", "confidence",
    "raw_ref", "dedup_key",
]

UPSERT = f"""
INSERT INTO transactions ({", ".join(COLS)})
VALUES ({", ".join(["%s"] * len(COLS))})
ON CONFLICT (raw_ref) DO UPDATE SET
    txn_date    = EXCLUDED.txn_date,
    amount      = EXCLUDED.amount,
    currency    = EXCLUDED.currency,
    txn_type    = EXCLUDED.txn_type,
    category    = EXCLUDED.category,
    -- Preserve AI/review-filled enrichment when the sheet leaves these blank (it usually
    -- does): a non-empty sheet value still wins, but an empty one keeps what enrich/review
    -- put there. The categorization_* provenance columns aren't touched at all here, so a
    -- plain re-load no longer wipes enrichment or churns the review queue. (To force a
    -- clean re-enrich of a month, use --replace-month, which deletes + re-inserts.)
    subcategory = COALESCE(NULLIF(EXCLUDED.subcategory, ''), transactions.subcategory),
    merchant    = COALESCE(NULLIF(EXCLUDED.merchant, ''), transactions.merchant),
    description = EXCLUDED.description,
    account     = EXCLUDED.account,
    source      = EXCLUDED.source,
    status      = EXCLUDED.status,
    confidence  = EXCLUDED.confidence,
    dedup_key   = EXCLUDED.dedup_key,
    updated_at  = now()
RETURNING (xmax = 0) AS inserted
"""

# --- month-scoped delete-and-reload (--replace-month) ------------------------
MONTH_RE = re.compile(r"^\d{4}-\d{2}$")

PLAIN_INSERT = f"""
INSERT INTO transactions ({", ".join(COLS)})
VALUES ({", ".join(["%s"] * len(COLS))})
"""

# Scope of the refresh: import rows for exactly this month. Nothing else.
DELETE_MONTH = """
DELETE FROM transactions
WHERE source = 'import' AND to_char(txn_date, 'YYYY-MM') = %s
"""

# Everything the refresh must NOT touch (other months + all non-import rows).
# Counted before and after to assert the operation stayed in scope.
PROTECTED_COUNT = """
SELECT count(*) FROM transactions
WHERE NOT (source = 'import' AND to_char(txn_date, 'YYYY-MM') = %s)
"""


def nullify(v: str | None):
    return None if v is None or (isinstance(v, str) and v.strip() == "") else v


def norm_amount(amount: str | None) -> str:
    """Stable 2dp string form of the amount for hashing (so 200 == 200.0 == 200.00)."""
    try:
        return f"{float(amount):.2f}"
    except (TypeError, ValueError):
        return str(amount or "")


def make_raw_ref(source, txn_date, category, amount, description, merchant, account) -> str:
    """Deterministic key for rows that arrive without one (manual daily entries).

    Content hash over amount+description+merchant+account so re-running the loader
    regenerates the identical key (idempotent upsert). Truly identical rows collide
    by design — disambiguate them in `description`. See db/README.md.
    """
    payload = "|".join(norm_amount(amount) if i == 0 else (x or "")
                       for i, x in enumerate([amount, description, merchant, account]))
    h = hashlib.sha256(payload.encode()).hexdigest()[:10]
    return f"{source or 'manual'}:{txn_date}:{category}:{h}"


def make_dedup_key(amount, txn_date, merchant, account) -> str:
    raw = f"{norm_amount(amount)}|{txn_date}|{merchant or ''}|{account or ''}"
    return hashlib.sha256(raw.encode()).hexdigest()


def build_values(row: dict) -> list:
    """Map one CSV row to the UPSERT column order, filling defaults and deriving
    raw_ref / dedup_key when the row doesn't supply them (manual capture sheet)."""
    g = {k: nullify(v) for k, v in row.items()}
    # `date` is the manual sheet's header; historical tidy CSVs use `txn_date`.
    txn_date = g.get("txn_date") or g.get("date")
    amount = g.get("amount")
    category = g.get("category")
    merchant = g.get("merchant")
    account = g.get("account")
    description = g.get("description")
    source = g.get("source") or "manual"

    raw_ref = g.get("raw_ref") or make_raw_ref(
        source, txn_date, category, amount, description, merchant, account)
    dedup_key = g.get("dedup_key") or make_dedup_key(amount, txn_date, merchant, account)

    return [
        txn_date, amount, g.get("currency") or "INR", g.get("txn_type") or "expense",
        category, g.get("subcategory"), merchant, description, account, source,
        g.get("status") or "confirmed", g.get("confidence") or 1.00,
        raw_ref, dedup_key,
    ]


def load_file(cur, path: str) -> tuple[int, int]:
    inserted = updated = 0
    with open(path, newline="") as fh:
        for row in csv.DictReader(fh):
            cur.execute(UPSERT, build_values(row))
            if cur.fetchone()[0]:
                inserted += 1
            else:
                updated += 1
    return inserted, updated


def read_rows(paths: list[str]) -> list[list]:
    """Parse every tidy row from the given files into UPSERT column order."""
    rows = []
    for path in paths:
        with open(path, newline="") as fh:
            rows.extend(build_values(row) for row in csv.DictReader(fh))
    return rows


# Dates are compared by Postgres, which reads them exactly as the insert will. A row that's already
# imported isn't new money: refusing it would send the owner to clear its cell, and so delete it.
OVERLAP = """
SELECT line.n - 1, app.first_day
FROM unnest(%s::text[], %s::text[]) WITH ORDINALITY AS line(day, raw_ref, n),
     (SELECT min(txn_date) AS first_day FROM transactions WHERE source = 'app') AS app
WHERE line.day::date >= app.first_day
  AND NOT EXISTS (SELECT 1 FROM transactions t WHERE t.raw_ref = line.raw_ref)
ORDER BY line.day::date, line.n
"""


def refuse_overlap(conn, paths: list[str]) -> None:
    """Stop, before anything is written, if a new row falls on or after the app's first entry."""
    rows = read_rows(paths)
    date_idx, amount_idx, what_idx, ref_idx = (COLS.index(c) for c in ("txn_date", "amount", "description", "raw_ref"))
    late = conn.execute(OVERLAP, ([vals[date_idx] for vals in rows], [vals[ref_idx] for vals in rows])).fetchall()
    if not late:
        return
    since = late[0][1]
    listed = "\n".join(f"  {rows[i][date_idx]}  {rows[i][amount_idx]:>10}  {rows[i][what_idx] or '(no description)'}"
                       for i, _ in late)
    raise SystemExit(
        f"refusing to load: {len(late)} new row(s) are dated on or after {since}, the first entry made in the "
        f"app, so they may already be there:\n{listed}\nNothing was written. Clear these cells and log "
        "anything missing in the app, or pass --allow-overlap if you're sure they aren't in it.")


def replace_month(conn, month: str, paths: list[str]) -> tuple[int, int]:
    """Month-scoped delete-and-reload for an in-progress month.

    In ONE transaction: delete source='import' rows for `month`, then insert the
    parsed rows. The DB becomes an exact mirror of the sheet for that month, so a
    cleared cell self-heals (upsert-on-raw_ref would leave the stale row behind).

    Scope is enforced three ways:
      1. Every parsed row is validated to be `month` + source='import' BEFORE any
         DB write — a stray row aborts the run without touching the DB.
      2. The DELETE is predicated on (source='import' AND that month) only.
      3. A before/after count of everything OUTSIDE that scope must be unchanged,
         asserted inside the transaction, else the whole thing rolls back.
    """
    txn_idx, source_idx = COLS.index("txn_date"), COLS.index("source")
    rows = read_rows(paths)

    # (1) Validate the insert side before mutating anything.
    for vals in rows:
        txn_date, source = vals[txn_idx], vals[source_idx]
        if not txn_date or txn_date[:7] != month:
            raise SystemExit(f"refusing --replace-month {month}: a row's txn_date "
                             f"{txn_date!r} is outside that month")
        if source != "import":
            raise SystemExit(f"refusing --replace-month {month}: a row's source "
                             f"{source!r} is not 'import' (refresh is import-only)")

    with conn.cursor() as cur:
        protected_before = cur.execute(PROTECTED_COUNT, (month,)).fetchone()[0]

        deleted = cur.execute(DELETE_MONTH, (month,)).rowcount
        for vals in rows:
            cur.execute(PLAIN_INSERT, vals)
        inserted = len(rows)

        # (3) Nothing outside (import, month) may have changed.
        protected_after = cur.execute(PROTECTED_COUNT, (month,)).fetchone()[0]
        if protected_before != protected_after:
            raise SystemExit(f"SCOPE VIOLATION: rows outside (import, {month}) changed "
                             f"({protected_before} -> {protected_after}); rolling back")

    conn.commit()
    print(f"--replace-month {month}: deleted={deleted}  inserted={inserted}")
    print(f"  scope: source='import' AND month={month} only "
          f"({protected_before} other rows untouched, verified before/after)")
    return deleted, inserted


def main(argv: list[str]) -> int:
    ap = argparse.ArgumentParser(description="Phase 0 loader: tidy CSV -> Postgres")
    ap.add_argument("--replace-month", metavar="YYYY-MM",
                    help="Delete-and-reload this month's source='import' rows "
                         "(for the in-progress current month). Default is upsert.")
    ap.add_argument("--allow-overlap", action="store_true",
                    help="Load rows dated on or after the first entry made in the app too. "
                         "Only when you're sure they aren't logged there: they'd count twice.")
    ap.add_argument("paths", nargs="+", help="tidy CSV path(s) or glob(s)")
    args = ap.parse_args(argv)

    paths: list[str] = []
    for arg in args.paths:
        paths.extend(sorted(glob.glob(arg)))
    if not paths:
        print("no input files", file=sys.stderr)
        return 2

    with psycopg.connect(DSN) as conn:
        if not args.allow_overlap:
            refuse_overlap(conn, paths)
        if args.replace_month:
            if not MONTH_RE.match(args.replace_month):
                print(f"--replace-month expects YYYY-MM, got {args.replace_month!r}",
                      file=sys.stderr)
                return 2
            replace_month(conn, args.replace_month, paths)
        else:
            with conn.cursor() as cur:
                grand_ins = grand_upd = 0
                for path in paths:
                    ins, upd = load_file(cur, path)
                    grand_ins += ins
                    grand_upd += upd
                    print(f"{os.path.basename(path):<40} inserted={ins:<4} updated={upd}")
            conn.commit()
            print(f"\nTOTAL inserted={grand_ins}  updated={grand_upd}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
