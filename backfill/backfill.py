#!/usr/bin/env python3
"""Phase 0 backfill — the unpivot (spec Sections 3 & 5).

Reads a pivoted monthly tab (categories x days grid exported to CSV) and emits
one tidy row per (category, day) cell that holds a number. Pass 1 only: fully
deterministic, no LLM. Messy multi-item cells stay intact in `description`.

Pipeline (spec Section 6): parse -> write tidy CSV -> eyeball -> load to DB.
This script does the parse + tidy CSV + reconciliation. It does NOT touch a DB.

Usage:
    python backfill.py "data/raw/...September 2025.csv" --out data/tidy/

Exit code is non-zero if reconciliation finds any mismatch.
"""
from __future__ import annotations

import argparse
import hashlib
import re
import sys
from pathlib import Path

import pandas as pd

# --- Sheet head -> canonical category (spec Section 2) -----------------------
# Keyed by the lower-cased, stripped text in the sheet's first column.
CATEGORY_MAP = {
    "utilities (electricity, water)": "Utilities",
    "miscellaneous": "Miscellaneous",
    "transport (petrol, tickets)": "Transport",
    "groceries": "Groceries",
    "eat out/order": "Eat Out/Order",
    "shopping | salon": "Shopping & Salon",
    "miscellenous | bills": "Bills",  # sic — sheet's spelling
    "home": "Home",
    "pg rent": "Rent",
    "investment": "Investment",
    # Going forward: log memberships/coaching under a Health/Fitness head so they
    # no longer land in Bills. Historical rows are moved by recategorize.py.
    "health/fitness": "Health/Fitness",
    "health | fitness": "Health/Fitness",
}

# txn_type per spec Section 3: investment for Investment, else expense.
INVESTMENT_CATEGORIES = {"Investment"}

# Structural rows in the first column that are NOT category heads. Anything in
# the first column that is none of these (and not a 'Remarks*' row) is treated
# as a category head and must be present in CATEGORY_MAP, else we fail loudly.
NON_HEAD_LABELS = {"heads", "date", "monthly expense sheet"}


class UnmappedHeadError(ValueError):
    """Raised when a sheet has a category head not in CATEGORY_MAP."""

MONTHS = {
    "january": 1, "february": 2, "march": 3, "april": 4, "may": 5, "june": 6,
    "july": 7, "august": 8, "september": 9, "october": 10, "november": 11,
    "december": 12,
}

# Reconciliation tolerance — cells are at most 2 decimal places.
TOL = 0.005


def parse_month(filename: str) -> tuple[int, int]:
    """Extract (year, month) from a file name.

    Accepts the real sheet's '... September 2025.csv' and the numeric
    'YYYY-MM...' form used by the synthetic examples (e.g. '2025-01-sample.csv').
    """
    m = re.search(r"([A-Za-z]+)\s+(\d{4})", filename)
    if m and m.group(1).lower() in MONTHS:
        return int(m.group(2)), MONTHS[m.group(1).lower()]
    m = re.search(r"(\d{4})-(\d{2})", filename)
    if m and 1 <= int(m.group(2)) <= 12:
        return int(m.group(1)), int(m.group(2))
    raise ValueError(f"Cannot find 'Month YYYY' or 'YYYY-MM' in filename: {filename!r}")


def to_amount(cell) -> float | None:
    """Parse a sheet cell into a positive amount, or None if it isn't a number."""
    if cell is None or (isinstance(cell, float) and pd.isna(cell)):
        return None
    text = str(cell).strip().replace(",", "")
    if text == "":
        return None
    try:
        return float(text)
    except ValueError:
        return None  # remark text in a number column, etc.


def clean_remark(cell) -> str | None:
    if cell is None or (isinstance(cell, float) and pd.isna(cell)):
        return None
    text = str(cell).strip()
    return text or None


def dedup_key(amount: float, date: str, merchant, account) -> str:
    raw = f"{amount}|{date}|{merchant or ''}|{account or ''}"
    return hashlib.sha256(raw.encode()).hexdigest()


def backfill(csv_path: Path) -> tuple[pd.DataFrame, dict, dict, float]:
    """Return (tidy_df, total_daily_by_day, category_total_by_cat, grand_total)."""
    year, month = parse_month(csv_path.name)
    ym = f"{year}-{month:02d}"
    raw = pd.read_csv(csv_path, header=None, dtype=str, keep_default_na=False)

    # Locate the day-number header row (first column == 'Date').
    header_idx = raw.index[raw[0].str.strip() == "Date"]
    if len(header_idx) == 0:
        raise ValueError("No 'Date' header row found")
    header_idx = header_idx[0]
    header = raw.iloc[header_idx]

    # Map column index -> day number; remember the 'Total' column index.
    day_cols: dict[int, int] = {}
    total_col: int | None = None
    for col in range(1, raw.shape[1]):
        label = str(header[col]).strip()
        if label.isdigit():
            day_cols[col] = int(label)
        elif label.lower() == "total":
            total_col = col

    rows = []
    category_total_by_cat: dict[str, float] = {}
    total_daily_by_day: dict[int, float] = {}
    grand_total = 0.0
    unmapped_heads: list[tuple[int, str]] = []  # (1-based row, head text)

    n = raw.shape[0]
    for i in range(header_idx + 1, n):
        first = str(raw.iat[i, 0]).strip()
        key = first.lower()

        if first == "Total Daily":
            for col, day in day_cols.items():
                val = to_amount(raw.iat[i, col])
                if val is not None:
                    total_daily_by_day[day] = val
            if total_col is not None:
                grand_total = to_amount(raw.iat[i, total_col]) or 0.0
            continue

        # Legitimate non-head rows: blanks, the HEADS banner, decorative title,
        # and every paired Remarks row (incl. budget hints like 'Remarks (~10k)').
        if key == "" or key.startswith("remarks") or key in NON_HEAD_LABELS:
            continue

        # Anything else in the first column is a CATEGORY HEAD. If it isn't in the
        # canonical map, do NOT silently skip it — collect it and fail loudly below.
        if key not in CATEGORY_MAP:
            unmapped_heads.append((i + 1, first))
            continue

        category = CATEGORY_MAP[key]
        txn_type = "investment" if category in INVESTMENT_CATEGORIES else "expense"

        # The paired Remarks row is the next row.
        remark_row = raw.iloc[i + 1] if i + 1 < n else None

        # Per-category total from the sheet's 'Total' column.
        if total_col is not None:
            cat_total = to_amount(raw.iat[i, total_col])
            if cat_total is not None:
                category_total_by_cat[category] = cat_total

        for col, day in day_cols.items():
            amount = to_amount(raw.iat[i, col])
            if amount is None:
                continue  # empty cell -> skip (edge case: empty)
            date = f"{year}-{month:02d}-{day:02d}"
            description = clean_remark(remark_row[col]) if remark_row is not None else None
            rows.append({
                "txn_date": date,
                "amount": round(amount, 2),
                "currency": "INR",
                "txn_type": txn_type,
                "category": category,
                "subcategory": None,
                "merchant": None,
                "description": description,
                "account": None,
                "source": "import",
                "status": "confirmed",
                "confidence": 1.00,
                "raw_ref": f"import:{ym}:{category}:d{day}",
                "dedup_key": dedup_key(round(amount, 2), date, None, None),
            })

    if unmapped_heads:
        listed = "; ".join(f"row {r}: {h!r}" for r, h in unmapped_heads)
        raise UnmappedHeadError(
            f"{ym}: {len(unmapped_heads)} unmapped category head(s): {listed}. "
            f"Add a mapping to CATEGORY_MAP (do not guess) and re-run.")

    tidy = pd.DataFrame(rows)
    return tidy, total_daily_by_day, category_total_by_cat, grand_total


def reconcile(tidy: pd.DataFrame, total_daily: dict, cat_total: dict,
              grand_total: float) -> bool:
    """Spec Section 5. Reconcile sheet-derived (source='import') rows against
    the sheet's own Total Daily row and per-category Total column.

    Note: the sheet's Total Daily INCLUDES Investment, so we sum all import
    rows (expense + investment). Income is a manual seed not in the sheet and
    is excluded by construction (source != 'import')."""
    sheet_rows = tidy[tidy["source"] == "import"]
    ok = True

    # Check 1 — per day.
    by_day = sheet_rows.copy()
    by_day["day"] = by_day["txn_date"].str.slice(8, 10).astype(int)
    day_sums = by_day.groupby("day")["amount"].sum().to_dict()
    all_days = sorted(set(day_sums) | set(total_daily))
    print("\n[Check 1] Per-day sum vs sheet 'Total Daily'")
    for day in all_days:
        got = round(day_sums.get(day, 0.0), 2)
        want = round(total_daily.get(day, 0.0), 2)
        if abs(got - want) > TOL:
            ok = False
            print(f"  MISMATCH day {day:>2}: computed {got} != sheet {want}")
    print(f"  grand total: computed {round(sheet_rows['amount'].sum(), 2)} "
          f"vs sheet {round(grand_total, 2)}")
    if abs(sheet_rows["amount"].sum() - grand_total) > TOL:
        ok = False
        print("  MISMATCH on grand total")

    # Check 2 — per category.
    cat_sums = sheet_rows.groupby("category")["amount"].sum().to_dict()
    print("\n[Check 2] Per-category sum vs sheet 'Total' column")
    for cat in sorted(set(cat_sums) | set(cat_total)):
        got = round(cat_sums.get(cat, 0.0), 2)
        want = round(cat_total.get(cat, 0.0), 2)
        flag = "" if abs(got - want) <= TOL else "  <-- MISMATCH"
        if flag:
            ok = False
        print(f"  {cat:<18} computed {got:>12} | sheet {want:>12}{flag}")

    return ok


def main() -> int:
    ap = argparse.ArgumentParser(description="Phase 0 backfill unpivot")
    ap.add_argument("csv", help="path to a monthly tab CSV")
    ap.add_argument("--out", default="data/tidy", help="output dir for tidy CSV")
    args = ap.parse_args()

    csv_path = Path(args.csv)
    tidy, total_daily, cat_total, grand_total = backfill(csv_path)

    year, month = parse_month(csv_path.name)
    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)
    out_path = out_dir / f"transactions_{year}-{month:02d}.csv"
    tidy.to_csv(out_path, index=False)

    print(f"Parsed {len(tidy)} rows from {csv_path.name}")
    print(f"Wrote tidy CSV -> {out_path}")

    ok = reconcile(tidy, total_daily, cat_total, grand_total)
    print("\n" + ("RECONCILIATION PASSED — 0 mismatches" if ok
                  else "RECONCILIATION FAILED — fix the parser before loading"))
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
