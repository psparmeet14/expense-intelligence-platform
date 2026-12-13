#!/usr/bin/env python3
"""Generate ~12 synthetic monthly pivot sheets for the Phase 6 public demo.

Emits CSVs in the exact layout backfill.py parses (categories x days grid,
paired Remarks rows, per-category Total column, Total Daily row), so the demo
instance exercises the REAL pipeline: backfill.py -> load.py -> app.

Design constraints (phase-6 spec, "Demo dataset task"):
  - ~12 months of history ending in a PARTIAL current month (run-rate demo).
  - Spend is BUDGET-AWARE: each budgeted category targets a fraction of its
    monthly budget so the dashboard shows a realistic mix of green (under) and
    red (over) bars, not all-green. A deterministic schedule (OVER_MONTHS) puts
    a handful of categories over budget across ~6 months; the rest stay green;
    the partial month shows a category PROJECTED over (the run-rate feature).
  - A couple of spiky one-offs (festival shopping, annual membership) so the
    spiky/sparse typical-spend badges have something to show.
  - Multi-item cells whose items sum exactly to the cell amount, so the
    Phase 5 split extractor auto-confirms them in a demo batch run.
  - Fully synthetic: generic merchants, no personal names, deterministic
    output via --seed so the dataset is reproducible.

Usage:
    python examples/generate_demo_months.py                # 12 months into examples/demo/
    python examples/generate_demo_months.py --months 12 --end 2026-07 --partial-day 15
"""
from __future__ import annotations

import argparse
import calendar
import csv
import random
from pathlib import Path

# Sheet head labels EXACTLY as backfill.py's CATEGORY_MAP expects (lower-cased match).
HEADS = [
    "Utilities (Electricity, Water)",
    "Miscellaneous",
    "Transport (Petrol, Tickets)",
    "Groceries",
    "Eat Out/Order",
    "Shopping | Salon",
    "Miscellenous | Bills",  # sic — matches the real sheet's spelling
    "Home",
    "PG rent",
    "Investment",
    "Health/Fitness",
]

# Budgeted heads (sheet label -> app category -> monthly budget). MUST match
# R__seed_category_budget.sql. Spend for these is targeted as a fraction of the
# budget so bar colors are intentional, not accidental.
BUDGET = {
    "Groceries": 6000,                     # -> Groceries
    "Eat Out/Order": 10000,                # -> Eat Out/Order
    "Transport (Petrol, Tickets)": 6000,   # -> Transport
    "Miscellenous | Bills": 5000,          # -> Bills
    "Miscellaneous": 8000,                 # -> Miscellaneous
    "Shopping | Salon": 12000,             # -> Shopping & Salon
}

# Which month indices each budgeted head goes OVER budget (red bar). 0-based, and
# repeating every 12 months so a longer pool (the demo's daily roll, Phase 13.2) keeps
# the year's pattern; in the default 12 months the last index is the partial month
# (shows PROJECTED over). Kept deliberately
# sparse: ~6 months carry a red bar, ~5 stay fully green. Shopping's one red
# month comes from the festival one-off instead of this schedule.
OVER_MONTHS = {
    "Groceries": {1, 8, 11},
    "Eat Out/Order": {3, 9},
    "Transport (Petrol, Tickets)": {9},
    "Miscellenous | Bills": {1, 7},
    "Miscellaneous": {7},
}

GREEN_BAND = (0.55, 0.82)   # fraction of budget on a normal month
RED_BAND = (1.08, 1.34)     # fraction of budget on a scheduled over-budget month

# (label, amount_range) pools per head; descriptions follow the sheet's
# "item (amount)" convention so enrich/split have realistic text to work with.
SINGLE_ITEMS = {
    "Utilities (Electricity, Water)": [("electricity bill", (700, 1600)), ("water bill", (150, 350))],
    "Miscellaneous": [("gift", (200, 900)), ("stationery", (60, 300)), ("movie", (200, 700)),
                      ("donation", (100, 500)), ("courier", (60, 200))],
    "Transport (Petrol, Tickets)": [("cab", (90, 350)), ("bus", (30, 120)), ("metro", (40, 90)),
                                    ("petrol", (300, 700)), ("auto", (60, 180))],
    "Groceries": [("veggies", (80, 350)), ("supermarket run", (250, 900)), ("milk, eggs", (60, 200)),
                  ("fruits", (100, 300)), ("kirana", (100, 400))],
    "Eat Out/Order": [("lunch", (120, 400)), ("food delivery", (180, 550)), ("coffee", (80, 250)),
                      ("dinner out", (300, 900)), ("snacks", (50, 200))],
    "Shopping | Salon": [("tshirt", (400, 1500)), ("haircut", (150, 400)), ("shoes", (900, 2500)),
                         ("skincare", (250, 700)), ("phone case", (200, 500))],
    "Miscellenous | Bills": [("mobile recharge", (239, 599)), ("internet bill", (499, 799)),
                             ("music subscription", (99, 199)), ("cloud storage", (75, 219))],
    "Health/Fitness": [("protein", (900, 1800)), ("badminton court", (200, 500)),
                       ("pharmacy", (100, 400))],
}

# Multi-item cells: (item1, item2) pools — amounts drawn per item, cell amount = sum.
MULTI_ITEMS = {
    "Groceries": [("veggies", "fruits"), ("milk", "bread"), ("rice", "dal")],
    "Eat Out/Order": [("tea", "samosa"), ("lunch", "coffee"), ("pizza", "dessert")],
    "Transport (Petrol, Tickets)": [("cab", "metro"), ("bus", "auto")],
}

# Unbudgeted variable heads keep the simple cell-count approach (no bar color).
UNBUDGETED_CELLS = {
    "Utilities (Electricity, Water)": (1, 2),
    "Health/Fitness": (0, 2),  # sparse on purpose -> 'sparse' badge
}

RENT = 11000          # fixed monthly
HOME_SUPPORT = 15000  # fixed monthly
INVEST_TARGET = 25000 # investment target from the budget seed


def month_iter(end_ym: str, months: int):
    """Yield (year, month) for `months` months ending at end_ym inclusive."""
    y, m = int(end_ym[:4]), int(end_ym[5:7])
    out = []
    for _ in range(months):
        out.append((y, m))
        m -= 1
        if m == 0:
            y, m = y - 1, 12
    return list(reversed(out))


def draw_item(rng: random.Random, head: str, room: int):
    """One item as a list of (label, amount) tuples (1 tuple, or 2 for a multi-item
    cell). `room` caps the draw so a category lands near its target instead of
    overshooting wildly on the last item."""
    if head in MULTI_ITEMS and room > 120 and rng.random() < 0.18:
        a_label, b_label = rng.choice(MULTI_ITEMS[head])
        a = rng.randint(40, max(45, min(300, room // 2)))
        b = rng.randint(40, max(45, min(300, room - a)))
        return [(a_label, a), (b_label, b)]
    label, (lo, hi) = rng.choice(SINGLE_ITEMS[head])
    hi = max(lo, min(hi, room))
    return [(label, rng.randint(lo, hi))]


def fill_to_target(rng: random.Random, head: str, target: float):
    """Emit realistic item-cells for a budgeted head summing ~= target. Amounts
    stay in their natural pool ranges (no scaling), so an over-budget grocery
    month reads as more/bigger baskets, not fake numbers."""
    cells, total = [], 0
    # Stop within ~one small item of the target so we land close without a big
    # final overshoot.
    while total < target - 40:
        items = draw_item(rng, head, int(target - total))
        cells.append(items)
        total += sum(a for _, a in items)
    return cells


def render(items) -> tuple[int, str]:
    """(cell amount, "label (amt) + label (amt)") — item amounts sum to the cell."""
    amount = sum(a for _, a in items)
    desc = " + ".join(f"{label} ({a})" for label, a in items)
    return amount, desc


def gen_month(rng, month_idx, year, month, last_day, days_in_month, is_partial,
              spiky_shopping, spiky_fitness):
    """Return {head: {day: (amount, description)}} for one month."""
    cells: dict[str, dict[int, tuple[float, str]]] = {h: {} for h in HEADS}

    def place(head: str, day: int, amount: float, desc: str):
        # One cell per (head, day); merge collisions by appending items so the
        # cell amount stays the sum of its items.
        if day in cells[head]:
            old_amt, old_desc = cells[head][day]
            cells[head][day] = (round(old_amt + amount, 2), f"{old_desc} + {desc}")
        else:
            cells[head][day] = (round(amount, 2), desc)

    # Fixed monthly rows.
    place("PG rent", 1, RENT, f"rent ({RENT})")
    place("Home", rng.randint(1, min(3, last_day)), HOME_SUPPORT, f"home support ({HOME_SUPPORT})")
    invest = rng.choice([INVEST_TARGET, INVEST_TARGET, INVEST_TARGET + 2500, INVEST_TARGET - 3000])
    place("Investment", rng.randint(1, min(5, last_day)), invest, f"index fund SIP ({invest})")

    # Budgeted variable heads — targeted spend => intentional bar colors. For the
    # partial month the target is scaled by the elapsed fraction, so the run-rate
    # projection (actual / elapsed) lands at the intended factor of the budget.
    elapsed = (last_day / days_in_month) if is_partial else 1.0
    for head, budget in BUDGET.items():
        lo, hi = RED_BAND if month_idx % 12 in OVER_MONTHS.get(head, ()) else GREEN_BAND
        target = rng.uniform(lo, hi) * budget * elapsed
        for items in fill_to_target(rng, head, target):
            amount, desc = render(items)
            place(head, rng.randint(1, last_day), amount, desc)

    # Unbudgeted variable heads — small, no bar color.
    for head, (lo, hi) in UNBUDGETED_CELLS.items():
        n = rng.randint(lo, hi)
        if n == 0:
            continue
        for day in rng.sample(range(1, last_day + 1), min(n, last_day)):
            amount, desc = render(draw_item(rng, head, 99999))
            place(head, day, amount, desc)

    # Spiky one-offs (full months only, so the partial month stays clean). The
    # festival pushes Shopping over its 15k budget for that one month.
    if spiky_shopping:
        place("Shopping | Salon", rng.randint(5, min(25, last_day)), 12000, "festival shopping (12000)")
    if spiky_fitness:
        place("Health/Fitness", rng.randint(2, min(20, last_day)), 14000, "gym annual membership (14000)")

    return cells


def write_sheet(path: Path, cells: dict[str, dict[int, tuple[float, str]]]):
    """Write one month in the pivot layout backfill.py parses."""
    ncols = 33  # label + days 1..31 + Total

    def row(label: str, by_day: dict[int, str], total: str = "") -> list[str]:
        r = [""] * ncols
        r[0] = label
        for day, val in by_day.items():
            r[day] = val
        r[32] = total
        return r

    out: list[list[str]] = []
    out.append(row("", {1: "MONTHLY EXPENSE SHEET"}))
    out.append([""] * ncols)
    out.append(["Date"] + [str(d) for d in range(1, 32)] + ["Total"])
    out.append(row("HEADS", {}))

    total_daily: dict[int, float] = {}
    grand = 0.0
    for head in HEADS:
        by_day = cells[head]
        amounts = {d: (f"{a:g}") for d, (a, _) in by_day.items()}
        remarks = {d: desc for d, (_, desc) in by_day.items()}
        cat_total = round(sum(a for a, _ in by_day.values()), 2)
        out.append(row(head, amounts, f"{cat_total:g}"))
        out.append(row("Remarks", remarks))
        for d, (a, _) in by_day.items():
            total_daily[d] = round(total_daily.get(d, 0.0) + a, 2)
        grand = round(grand + cat_total, 2)

    out.append([""] * ncols)
    out.append(row("Total Daily", {d: f"{v:g}" for d, v in sorted(total_daily.items())}, f"{grand:g}"))

    with path.open("w", newline="") as fh:
        csv.writer(fh).writerows(out)
    return grand, {h: round(sum(a for a, _ in cells[h].values()), 2) for h in BUDGET}


def main() -> int:
    ap = argparse.ArgumentParser(description="Generate synthetic demo months (pivot layout)")
    ap.add_argument("--months", type=int, default=12)
    # Pinned (not "today") so the tracked examples/demo, the deployed demo, and the synthetic
    # golden eval set all come from the same bytes. Bump deliberately when refreshing the demo.
    ap.add_argument("--end", default="2026-11", help="last month YYYY-MM (generated as partial)")
    ap.add_argument("--partial-day", type=int, default=30,
                    help="cutoff day for the final (current) month")
    ap.add_argument("--out", default="examples/demo")
    ap.add_argument("--seed", type=int, default=42)
    args = ap.parse_args()

    rng = random.Random(args.seed)
    out_dir = Path(args.out)
    out_dir.mkdir(parents=True, exist_ok=True)

    ym_list = month_iter(args.end, args.months)
    # Festival + membership land on GREEN scheduled months so their spike stands
    # out (festival = Shopping's one red month; membership is unbudgeted flavor).
    # Once a year: months 5 and 10 of every 12.

    over_report = []
    for idx, (year, month) in enumerate(ym_list):
        is_partial = (year, month) == ym_list[-1]
        days_in_month = calendar.monthrange(year, month)[1]
        last_day = args.partial_day if is_partial else days_in_month
        cells = gen_month(rng, idx, year, month, last_day, days_in_month, is_partial,
                          spiky_shopping=idx % 12 == 5,
                          spiky_fitness=idx % 12 == 10)
        path = out_dir / f"{year}-{month:02d}-demo.csv"
        grand, cat_totals = write_sheet(path, cells)

        # Report over-budget categories (projected for the partial month).
        elapsed = (last_day / days_in_month) if is_partial else 1.0
        overs = []
        for head, budget in BUDGET.items():
            projected = cat_totals[head] / elapsed
            if projected > budget:
                overs.append(head.split(" (")[0].split(" |")[0])
        over_report.append((f"{year}-{month:02d}", overs, is_partial))
        tag = " (partial)" if is_partial else ""
        print(f"{path}  grand-total {grand:>9g}{tag}")

    print(f"\n{len(ym_list)} synthetic months written to {out_dir}/ (seed {args.seed})")
    print("Over-budget bars per month (red):")
    for ym, overs, partial in over_report:
        proj = " [projected]" if partial and overs else ""
        print(f"  {ym}: {', '.join(overs) if overs else '— all green'}{proj}")
    print("Verify each through the real parser: backfill.py <file> --out <tidy-dir>")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
