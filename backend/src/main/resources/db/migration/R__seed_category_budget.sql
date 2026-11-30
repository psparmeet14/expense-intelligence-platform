-- Repeatable · default per-category monthly budgets for a FRESH database (spec Section 2).
-- Illustrative round numbers (Phase 9) — not anyone's real budget. Idempotent:
-- ON CONFLICT DO NOTHING, so an existing database keeps its own budgets when this file
-- changes; only a fresh DB gets these defaults.
--
-- effective_from = start of the earliest supported history (Mar 2025) so every loaded month
-- has a budget; effective_to NULL = active. Utilities/Home/Rent intentionally unbudgeted.
-- The synthetic demo generator (examples/generate_demo_months.py) mirrors these values.
INSERT INTO category_budget (category, monthly_budget, currency, effective_from, effective_to)
VALUES
    ('Miscellaneous',     8000, 'INR', DATE '2025-03-01', NULL),
    ('Transport',         6000, 'INR', DATE '2025-03-01', NULL),
    ('Groceries',         6000, 'INR', DATE '2025-03-01', NULL),
    ('Eat Out/Order',    10000, 'INR', DATE '2025-03-01', NULL),
    ('Shopping & Salon', 12000, 'INR', DATE '2025-03-01', NULL),
    ('Bills',             5000, 'INR', DATE '2025-03-01', NULL),
    ('Investment',       25000, 'INR', DATE '2025-03-01', NULL)
ON CONFLICT (category, effective_from) DO NOTHING;
