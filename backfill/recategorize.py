#!/usr/bin/env python3
"""Recategorize mis-filed rows to their real category (data-honesty pass).

Loader-based sibling of reclassify.py: run AFTER load.py, so it reapplies on every
(re)load (load.py upserts the parsed category back, so the correction must re-run).

Driven by a human-curated `data/recategorizations.txt` of `raw_ref = Category`
lines. Only the category changes — txn_type stays as-is (these are real expenses,
just filed under the wrong head). raw_ref keeps encoding the *parsed* category
(`import:{YYYY-MM}:Bills:...`), so §5 per-category reconciliation still ties to the
sheet (reconcile_sql groups by the raw_ref category, not the corrected column).

Idempotent: each UPDATE only touches rows not already in the target category.

Usage:
    python recategorize.py                        # reads data/recategorizations.txt
    python recategorize.py path/to/moves.txt
"""
from __future__ import annotations

import os
import sys

import psycopg

DSN = os.environ.get("EIP_DSN", "host=localhost port=5433 dbname=eip user=postgres password=eip")
DEFAULT_LIST = "data/recategorizations.txt"

RECATEGORIZE = """
UPDATE transactions
SET category = %s, updated_at = now()
WHERE source = 'import' AND raw_ref = ANY(%s) AND category <> %s
RETURNING raw_ref
"""


def read_moves(path: str) -> dict[str, str]:
    """Parse `raw_ref = Category` lines into {raw_ref: category}."""
    moves: dict[str, str] = {}
    with open(path) as fh:
        for line in fh:
            s = line.split("#", 1)[0].strip()
            if not s:
                continue
            if "=" not in s:
                raise ValueError(f"bad line (expected 'raw_ref = Category'): {line.rstrip()!r}")
            ref, cat = s.split("=", 1)
            moves[ref.strip()] = cat.strip()
    return moves


def main(argv: list[str]) -> int:
    path = argv[0] if argv else DEFAULT_LIST
    if not os.path.exists(path):
        print(f"recategorization list not found: {path} — nothing to do", file=sys.stderr)
        return 1

    moves = read_moves(path)
    if not moves:
        print(f"{path} is empty — nothing to recategorize")
        return 0

    # Group refs by target category → one UPDATE per target.
    by_cat: dict[str, list[str]] = {}
    for ref, cat in moves.items():
        by_cat.setdefault(cat, []).append(ref)

    total_changed = 0
    with psycopg.connect(DSN) as conn, conn.cursor() as cur:
        all_refs = list(moves)
        cur.execute("SELECT raw_ref FROM transactions WHERE source='import' AND raw_ref = ANY(%s)",
                    (all_refs,))
        found = {r for (r,) in cur.fetchall()}
        missing = [r for r in all_refs if r not in found]

        for cat, refs in sorted(by_cat.items()):
            cur.execute(RECATEGORIZE, (cat, refs, cat))
            changed = [r for (r,) in cur.fetchall()]
            total_changed += len(changed)
            print(f"-> {cat}: {len(changed)} changed (of {len(refs)} listed)")

    print(f"listed moves: {len(moves)}  |  recategorized this run: {total_changed} "
          f"(already-correct rows skipped)")
    if missing:
        print(f"  WARNING: {len(missing)} listed ref(s) NOT found (typo?): {missing}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
