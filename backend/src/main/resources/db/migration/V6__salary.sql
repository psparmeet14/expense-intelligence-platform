-- V6 · monthly salary, date-versioned like category_budget (Phase 12).
--
-- A row applies from effective_from through effective_to (NULL = still active); readers ask
-- "which row is active on the 1st of month M", so a raise from month M never rewrites what
-- earlier months saved. Single-user, like user_profile.
--
-- This becomes the ONE home of the income figure: the Phase 7 profile value is carried over
-- (applied from the first recorded month, since no earlier history exists) and the profile
-- column is dropped, so the Advisor and the Overview cannot disagree.
CREATE TABLE salary (
    effective_from DATE          NOT NULL,
    monthly_salary DECIMAL(12,2) NOT NULL,
    effective_to   DATE          NULL,
    CONSTRAINT pk_salary          PRIMARY KEY (effective_from),
    CONSTRAINT ck_salary_positive CHECK (monthly_salary > 0),
    CONSTRAINT ck_salary_range    CHECK (effective_to IS NULL OR effective_to >= effective_from)
);

INSERT INTO salary (effective_from, monthly_salary)
SELECT COALESCE((SELECT date_trunc('month', min(txn_date))::date FROM transactions),
                date_trunc('month', current_date)::date),
       monthly_income
FROM user_profile
WHERE id = 1 AND monthly_income > 0;

ALTER TABLE user_profile DROP COLUMN monthly_income;
