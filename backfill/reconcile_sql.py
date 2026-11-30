#!/usr/bin/env python3
"""Phase 0 reconciliation as SQL (spec Section 5), against the loaded table.

For each month CSV we parse the sheet's own totals (the `Total Daily` row and
the per-category `Total` column) into two staging tables, then diff them in SQL
against aggregates of the loaded `transactions`. Sheet-derived rows are
source='import' (expense + investment); income (source='manual') is excluded
by construction, matching the spec.

A mismatch = a parsing/load bug. Require zero rows returned by both diffs.

Usage:
    python reconcile_sql.py "data/raw/...September 2025.csv" [more months...]
"""
from __future__ import annotations

import os
import sys

import psycopg

from backfill import backfill, parse_month

DSN = os.environ.get("EIP_DSN", "host=localhost port=5433 dbname=eip user=postgres password=eip")
TOL = 0.005

DDL = """
CREATE TEMP TABLE sheet_total_daily (
    ym    CHAR(7)       NOT NULL,
    day   INT           NOT NULL,
    total DECIMAL(12,2) NOT NULL,
    PRIMARY KEY (ym, day)
);
CREATE TEMP TABLE sheet_total_category (
    ym       CHAR(7)       NOT NULL,
    category VARCHAR(40)   NOT NULL,
    total    DECIMAL(12,2) NOT NULL,
    PRIMARY KEY (ym, category)
);
"""

# Check 1: per (month, day). FULL OUTER JOIN so a day present on only one side
# also surfaces. Sum over sheet-derived rows only.
DIFF_DAILY = """
WITH db AS (
    SELECT to_char(txn_date, 'YYYY-MM') AS ym,
           EXTRACT(DAY FROM txn_date)::int AS day,
           SUM(amount) AS total
    FROM transactions
    -- Sum ALL import rows regardless of txn_type (expense + investment + transfer):
    -- the sheet's Total Daily includes reclassified card settlements, so filtering
    -- by txn_type here would false-alarm. Keep this predicate txn_type-agnostic (spec §5.1).
    WHERE source = 'import'
      -- Only reconcile the months we were asked about; ignore other loaded months.
      AND to_char(txn_date, 'YYYY-MM') IN (SELECT ym FROM sheet_total_daily)
    GROUP BY 1, 2
)
SELECT COALESCE(db.ym, s.ym) AS ym,
       COALESCE(db.day, s.day) AS day,
       db.total AS db_total,
       s.total  AS sheet_total
FROM db
FULL OUTER JOIN sheet_total_daily s ON s.ym = db.ym AND s.day = db.day
WHERE ABS(COALESCE(db.total, 0) - COALESCE(s.total, 0)) > %s
ORDER BY 1, 2;
"""

DIFF_CATEGORY = """
WITH db AS (
    -- Group by the PARSED category encoded in raw_ref (import:YYYY-MM:Category:dN),
    -- not the current `category` column: post-load recategorization corrections
    -- (recategorize.py) move rows to a truer category, but reconciliation must
    -- still tie to the sheet's head structure. txn_type-agnostic too (spec §5.1).
    SELECT to_char(txn_date, 'YYYY-MM') AS ym,
           split_part(raw_ref, ':', 3)  AS category,
           SUM(amount)                  AS total
    FROM transactions
    WHERE source = 'import'
      AND to_char(txn_date, 'YYYY-MM') IN (SELECT ym FROM sheet_total_category)
    GROUP BY 1, 2
)
SELECT COALESCE(db.ym, s.ym) AS ym,
       COALESCE(db.category, s.category) AS category,
       db.total AS db_total,
       s.total  AS sheet_total
FROM db
FULL OUTER JOIN sheet_total_category s ON s.ym = db.ym AND s.category = db.category
WHERE ABS(COALESCE(db.total, 0) - COALESCE(s.total, 0)) > %s
ORDER BY 1, 2;
"""


def main(argv: list[str]) -> int:
    if not argv:
        print("usage: reconcile_sql.py <month.csv> [...]", file=sys.stderr)
        return 2

    with psycopg.connect(DSN) as conn, conn.cursor() as cur:
        cur.execute(DDL)
        for path in argv:
            year, month = parse_month(os.path.basename(path))
            ym = f"{year}-{month:02d}"
            _, total_daily, cat_total, _ = backfill_totals(path)
            for day, total in total_daily.items():
                cur.execute(
                    "INSERT INTO sheet_total_daily (ym, day, total) VALUES (%s,%s,%s)",
                    (ym, day, total))
            for cat, total in cat_total.items():
                cur.execute(
                    "INSERT INTO sheet_total_category (ym, category, total) VALUES (%s,%s,%s)",
                    (ym, cat, total))

        cur.execute(DIFF_DAILY, (TOL,))
        daily_bad = cur.fetchall()
        cur.execute(DIFF_CATEGORY, (TOL,))
        cat_bad = cur.fetchall()
        # Phase 3: app-entered rows have no sheet counterpart; the gate is source='import'
        # by definition. Report how many are excluded so the scope is explicit.
        cur.execute("SELECT count(*) FROM transactions WHERE source = 'app'")
        app_rows = cur.fetchone()[0]

    if app_rows:
        print(f"[scope]   {app_rows} app-entered row(s) excluded — reconciliation covers source='import' only.")
    print("[Check 1] per-day  (transactions vs sheet 'Total Daily'):", end=" ")
    print("OK" if not daily_bad else f"{len(daily_bad)} MISMATCH(es)")
    for ym, day, dbt, sht in daily_bad:
        print(f"   {ym} day {day}: db={dbt} sheet={sht}")

    print("[Check 2] per-cat  (transactions vs sheet 'Total' column):", end=" ")
    print("OK" if not cat_bad else f"{len(cat_bad)} MISMATCH(es)")
    for ym, cat, dbt, sht in cat_bad:
        print(f"   {ym} {cat}: db={dbt} sheet={sht}")

    ok = not daily_bad and not cat_bad
    print("\n" + ("SQL RECONCILIATION PASSED — 0 mismatches"
                  if ok else "SQL RECONCILIATION FAILED"))
    return 0 if ok else 1


def backfill_totals(path):
    """Thin wrapper so the import surface from backfill stays explicit."""
    from pathlib import Path
    return backfill(Path(path))


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
