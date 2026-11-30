#!/usr/bin/env python3
"""Apply merchant_map rule files to the DB (Phase 2 §7 curated + Phase 2.5 §6 learned).

Loader-based sibling of recategorize.py: run AFTER load.py. With no args it applies BOTH
committed files, curated first so a learned rule sharing a pattern wins:
  1. data/merchant_map.txt          — hand-curated, match-only (no merchant column)
  2. data/merchant_map_learned.txt  — exported from the table by export_merchant_map.py
                                      (review-taught rules; carry the canonical merchant)

Human gate on purpose: unreviewed model output NEVER lands here automatically (that
would launder guesses into your trusted rules). Curated rules are appended by hand
after eyeballing; learned rules enter the TABLE only through a review CONFIRM and reach
this file only via the export.

File format — one rule per line, pipe-delimited (category names contain '/' and '&',
so '|' is the safe delimiter). Subcategory and Merchant are optional:
    pattern | Category | Subcategory | Merchant
e.g.
    uber%       | Transport | Ride-hailing
    %netflix%   | Bills     | Subscriptions | Netflix
    %landlord%  | Rent      |
Patterns are SQL LIKE (case-insensitive): use %wildcards% for substring matching.
'#' starts a comment. Idempotent: re-running upserts (0 new on unchanged files).

Usage:
    python apply_merchant_map.py                 # applies both default files (if present)
    python apply_merchant_map.py path/to/rules.txt
"""
from __future__ import annotations

import os
import sys

import psycopg

DSN = os.environ.get("EIP_DSN", "host=localhost port=5433 dbname=eip user=postgres password=eip")
DEFAULT_LISTS = ["data/merchant_map.txt", "data/merchant_map_learned.txt"]

UPSERT = """
INSERT INTO merchant_map (merchant_pattern, category, subcategory, merchant)
VALUES (%s, %s, %s, %s)
ON CONFLICT (merchant_pattern)
DO UPDATE SET category = EXCLUDED.category,
              subcategory = EXCLUDED.subcategory,
              merchant = EXCLUDED.merchant
"""


def read_rules(path: str) -> list[tuple[str, str, str | None, str | None]]:
    """Parse `pattern | Category | Subcategory? | Merchant?` lines."""
    rules: list[tuple[str, str, str | None, str | None]] = []
    with open(path) as fh:
        for line in fh:
            s = line.split("#", 1)[0].strip()
            if not s:
                continue
            parts = [p.strip() for p in s.split("|")]
            if len(parts) < 2 or not parts[0] or not parts[1]:
                raise ValueError(
                    f"bad line (expected 'pattern | Category | Subcategory? | Merchant?'): {line.rstrip()!r}")
            pattern, category = parts[0], parts[1]
            subcategory = parts[2] if len(parts) >= 3 and parts[2] else None
            merchant = parts[3] if len(parts) >= 4 and parts[3] else None
            rules.append((pattern, category, subcategory, merchant))
    return rules


def apply_file(path: str) -> int:
    rules = read_rules(path)
    if not rules:
        print(f"{path} is empty — no rules to apply")
        return 0
    with psycopg.connect(DSN) as conn, conn.cursor() as cur:
        cur.executemany(UPSERT, rules)
    print(f"applied {len(rules)} merchant_map rule(s) from {path}")
    return len(rules)


def main(argv: list[str]) -> int:
    paths = argv if argv else [p for p in DEFAULT_LISTS if os.path.exists(p)]
    if not paths:
        print("no merchant_map files found — nothing to do", file=sys.stderr)
        return 1
    missing = [p for p in paths if not os.path.exists(p)]
    if missing:
        print(f"merchant_map file(s) not found: {missing}", file=sys.stderr)
        return 1

    total = sum(apply_file(p) for p in paths)
    print(f"total: {total} rule(s) across {len(paths)} file(s)")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
