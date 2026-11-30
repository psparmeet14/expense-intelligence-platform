-- V2 · AI categorization — merchant/subcategory already existed in V1; this adds the
-- categorization PROVENANCE columns + the closed subcategory taxonomy table.
--
-- IF NOT EXISTS is deliberate: the dev volume already had these applied by hand
-- (db/ai_categorization_delta.sql) before Flyway was adopted, so on that DB V2 runs
-- after the V1 baseline and must be a safe no-op; on a fresh volume it creates them.
-- The taxonomy is SEEDED by the repeatable R__seed_category_subcategory migration.

ALTER TABLE transactions
    ADD COLUMN IF NOT EXISTS categorization_source     VARCHAR(12),   -- RULE|LLM
    ADD COLUMN IF NOT EXISTS categorization_confidence DECIMAL(3,2),  -- enricher self-reported score
    ADD COLUMN IF NOT EXISTS categorization_status     VARCHAR(16);   -- AUTO_CONFIRMED|PENDING_REVIEW|REJECTED

CREATE TABLE IF NOT EXISTS category_subcategory (
    category     VARCHAR(40) NOT NULL,
    subcategory  VARCHAR(40) NOT NULL,
    CONSTRAINT pk_category_subcategory PRIMARY KEY (category, subcategory)
);
