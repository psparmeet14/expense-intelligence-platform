#!/usr/bin/env python3
"""Reclassify settlement/transfer rows to txn_type='transfer' (data-fix spec Part 1/3).

Loader-based, NOT Flyway (spec §2): run as a step AFTER load.py. Because it runs in
the load pipeline (not at DB startup), it reapplies on every (re)load and survives
re-parses and volume rebuilds — a Flyway migration would no-op on a fresh volume.

Driven by human-curated lists of raw_refs (spec §2: financial data → human-in-the-
loop). raw_ref (`import:{YYYY-MM}:Category:d{day}`) is deterministic and stable
across re-parses, so the lists stay valid. Two lists, both settled/moved money
that is not consumption:
  - data/cc_settlements.txt  — credit-card bill payments (settle logged
    purchases). All confirmed entries sit under Bills per spec — the typo-guard
    below checks that assumption for this list only.
  - data/cash_transfers.txt  — ATM/cash withdrawals (spend logged separately).
    Filed under whatever category the sheet happened to log the withdrawal in
    (Bills, Miscellaneous, ...) — no single-category assumption for this list.

Idempotent: the UPDATE only touches rows still typed as non-transfer, so a re-run
changes 0 rows.

Usage:
    python reclassify.py                    # reads the DEFAULT_LISTS that exist
    python reclassify.py path/to/list.txt   # or explicit list file(s)
"""
from __future__ import annotations

import os
import sys

import psycopg

DSN = os.environ.get("EIP_DSN", "host=localhost port=5433 dbname=eip user=postgres password=eip")
DEFAULT_LISTS = ["data/cc_settlements.txt", "data/cash_transfers.txt"]

# Lists whose refs are all expected to be category='Bills' (spec assumption:
# every confirmed card-bill entry sits under Bills). Checked by the typo-guard
# below; cash_transfers.txt is deliberately excluded — it spans categories.
BILLS_ONLY_LISTS = {"data/cc_settlements.txt"}

# Reclassify only source='import' rows on the curated list that aren't already
# transfers. RETURNING lets us report exactly which rows flipped this run.
RECLASSIFY = """
UPDATE transactions
SET txn_type = 'transfer', updated_at = now()
WHERE source = 'import' AND raw_ref = ANY(%s) AND txn_type <> 'transfer'
RETURNING raw_ref
"""


def read_refs(path: str) -> list[str]:
    """One raw_ref per line; blank lines and `# comments` ignored."""
    refs = []
    with open(path) as fh:
        for line in fh:
            s = line.split("#", 1)[0].strip()
            if s:
                refs.append(s)
    return refs


def main(argv: list[str]) -> int:
    paths = argv if argv else [p for p in DEFAULT_LISTS if os.path.exists(p)]
    if not paths:
        print(f"no transfer list found (looked for {DEFAULT_LISTS}) — nothing to reclassify",
              file=sys.stderr)
        return 1

    refs_by_file = {p: read_refs(p) for p in paths}
    refs = sorted({r for rs in refs_by_file.values() for r in rs})
    if not refs:
        print(f"{paths} empty — nothing to reclassify")
        return 0

    # Only refs from a BILLS_ONLY_LISTS file are expected to be category='Bills'.
    bills_only_refs = {r for p, rs in refs_by_file.items() if p in BILLS_ONLY_LISTS for r in rs}

    with psycopg.connect(DSN) as conn, conn.cursor() as cur:
        # Typo guard: surface any listed ref that doesn't match an import row, or
        # (for cc_settlements.txt only) matches a row that isn't in Bills.
        cur.execute("SELECT raw_ref, category FROM transactions "
                    "WHERE source='import' AND raw_ref = ANY(%s)", (refs,))
        found = dict(cur.fetchall())
        missing = [r for r in refs if r not in found]
        non_bills = sorted(r for r, c in found.items() if c != "Bills" and r in bills_only_refs)

        cur.execute(RECLASSIFY, (refs,))
        changed = [row[0] for row in cur.fetchall()]

    print(f"listed refs:            {len(refs)}")
    print(f"matched import rows:    {len(found)}")
    if missing:
        print(f"  WARNING: {len(missing)} listed ref(s) NOT found (typo?): {missing}")
    if non_bills:
        print(f"  WARNING: {len(non_bills)} cc_settlements.txt ref(s) are NOT "
              f"category='Bills' (expected for card bills): {non_bills}")
    print(f"reclassified this run:  {len(changed)}  (rows already 'transfer' were skipped)")
    if changed:
        for r in sorted(changed):
            print(f"    -> transfer: {r}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
