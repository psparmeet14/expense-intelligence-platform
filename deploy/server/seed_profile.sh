#!/usr/bin/env bash
# Seed a synthetic profile so the demo's Advisor tab and salary card show real numbers (age,
# savings target, liquid savings, and a salary covering every demo month — Phase 12 moved
# income to the date-versioned salary table), and pin the demo's budgets to the defaults in
# R__seed_category_budget.sql (that seed is ON CONFLICT DO NOTHING, so a DB created
# before a default changed keeps its old values — this brings the demo in line).
# Phase 13.3: monthly commitments (the five fixed categories' budgets, marked as set) and two
# set-asides from the window's first month, with the festival-shopping rows paid from
# "Festivals & gifts". Flexible money: 1,10,000 − 58,000 − 7,000 = 45,000.
# Phase 13.4: from the 8th, last month's wrap-up is marked done. Visitors have no Done button, so
# without this they'd never see the weekly check-in.
# Run after load_demo.sh, before snapshot_baseline.sh; the daily roll runs it too. Needs the
# V10 schema (check_in): after a ship that adds a migration, re-migrate the pool (runbook).
# Idempotent. All values synthetic.
#   /opt/eip/bin/seed_profile.sh
set -euo pipefail
cd /opt/eip
docker compose -f docker-compose.prod.yml exec -T db psql -U postgres -d eip -v ON_ERROR_STOP=1 -c "
  UPDATE user_profile
     SET birth_year = 1994,
         savings_target_pct = 20,
         liquid_savings = 250000,
         liquid_savings_as_of = CURRENT_DATE,
         updated_at = now()
   WHERE id = 1;" -c "
  DELETE FROM salary;" -c "
  INSERT INTO salary (effective_from, monthly_salary)
  SELECT COALESCE(date_trunc('month', min(txn_date))::date, date_trunc('month', current_date)::date), 110000
  FROM transactions;"
# Budgets: the defaults, plus commitments for Rent, Home and Utilities (unbudgeted by default).
# A category with no budget yet gets one from the window's first month.
docker compose -f docker-compose.prod.yml exec -T db psql -U postgres -d eip -v ON_ERROR_STOP=1 -c "
  CREATE TEMP TABLE demo_budget (category VARCHAR(40), budget DECIMAL(12,2));
  INSERT INTO demo_budget VALUES ('Miscellaneous', 8000), ('Transport', 6000), ('Groceries', 6000),
         ('Eat Out/Order', 10000), ('Shopping & Salon', 12000), ('Bills', 5000), ('Investment', 25000),
         ('Rent', 11000), ('Home', 15000), ('Utilities', 2000);
  UPDATE category_budget b
     SET monthly_budget = v.budget
    FROM demo_budget v
   WHERE b.category = v.category AND b.effective_to IS NULL;
  INSERT INTO category_budget (category, monthly_budget, currency, effective_from)
  SELECT v.category, v.budget, 'INR',
         (SELECT COALESCE(date_trunc('month', min(txn_date))::date, date_trunc('month', current_date)::date) FROM transactions)
    FROM demo_budget v
   WHERE NOT EXISTS (SELECT 1 FROM category_budget b WHERE b.category = v.category AND b.effective_to IS NULL);
  UPDATE user_profile SET commitments_set = TRUE, updated_at = now(),
         commitments_since = (SELECT COALESCE(date_trunc('month', min(txn_date))::date, date_trunc('month', current_date)::date) FROM transactions)
   WHERE id = 1;"
# Set-asides, rebuilt each time from the window's first month (deleting them frees their
# payments: ON DELETE SET NULL). Festival shopping is what Festivals & gifts is for.
docker compose -f docker-compose.prod.yml exec -T db psql -U postgres -d eip -v ON_ERROR_STOP=1 -c "
  DELETE FROM set_aside;
  INSERT INTO set_aside (name, target, started_on)
  SELECT v.name, v.target,
         (SELECT COALESCE(date_trunc('month', min(txn_date))::date, date_trunc('month', current_date)::date) FROM transactions)
    FROM (VALUES ('Phone', 60000::DECIMAL(12,2)), ('Festivals & gifts', NULL)) AS v(name, target);
  INSERT INTO set_aside_amount (set_aside_id, effective_from, monthly_amount)
  SELECT s.id, s.started_on, v.amount
    FROM set_aside s JOIN (VALUES ('Phone', 4000), ('Festivals & gifts', 3000)) AS v(name, amount) ON v.name = s.name;
  UPDATE transactions
     SET set_aside_id = (SELECT id FROM set_aside WHERE name = 'Festivals & gifts')
   WHERE txn_type = 'expense' AND description ILIKE 'festival shopping%';"
# The database's date is the app's (UTC).
docker compose -f docker-compose.prod.yml exec -T db psql -U postgres -d eip -v ON_ERROR_STOP=1 -c "
  DELETE FROM check_in;
  INSERT INTO check_in (kind, period_start)
  SELECT 'month', (date_trunc('month', CURRENT_DATE) - interval '1 month')::date
   WHERE extract(day FROM CURRENT_DATE) >= 8;"
echo "demo profile + salary + budgets + commitments + set-asides seeded (all synthetic)"
