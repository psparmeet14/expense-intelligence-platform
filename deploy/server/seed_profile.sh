#!/usr/bin/env bash
# Seed a synthetic profile so the demo's Advisor tab and salary card show real numbers (age,
# savings target, liquid savings, and a salary covering every demo month — Phase 12 moved
# income to the date-versioned salary table), and pin the demo's budgets to the defaults in
# R__seed_category_budget.sql (that seed is ON CONFLICT DO NOTHING, so a DB created
# before a default changed keeps its old values — this brings the demo in line).
# Run after load_demo.sh, before snapshot_baseline.sh. Idempotent. All values synthetic.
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
docker compose -f docker-compose.prod.yml exec -T db psql -U postgres -d eip -v ON_ERROR_STOP=1 -c "
  UPDATE category_budget b
     SET monthly_budget = v.budget
    FROM (VALUES ('Miscellaneous', 8000), ('Transport', 6000), ('Groceries', 6000),
                 ('Eat Out/Order', 10000), ('Shopping & Salon', 12000), ('Bills', 5000),
                 ('Investment', 25000)) AS v(category, budget)
   WHERE b.category = v.category AND b.effective_to IS NULL;"
echo "demo profile + salary + budgets seeded (synthetic age/target/liquid savings, salary, default budgets)"
