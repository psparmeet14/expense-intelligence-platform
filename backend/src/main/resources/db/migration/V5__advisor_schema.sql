-- V5 · Advisor foundation (Phase 7). Two config/reference tables the grounded
-- financial-advice engine needs. No transaction data is touched, so the
-- reconciliation gate is unaffected by construction.
--
-- user_profile: a SINGLE user-asserted row (single-user app). CHECK (id = 1)
-- enforces the singleton so the advisor always reads exactly one row. version =
-- JPA @Version optimistic lock (same pattern as transactions.version in V3); the
-- profile PATCH sends the version it read. monthly_income NULL is valid — the
-- engine returns PROFILE_INCOMPLETE rather than inventing an income.
--
-- category_nature: essential vs discretionary per (category, subcategory). A row
-- whose subcategory is '' is the CATEGORY DEFAULT; a specific-subcategory row
-- overrides it. Seeded by R__seed_category_nature (DDL here, data there — the same
-- split as category_subcategory in V2 + its R__ seed). '' is used instead of NULL
-- so the composite PK stays clean and the seed's ON CONFLICT works.

CREATE TABLE user_profile (
    id                   INT           NOT NULL DEFAULT 1,
    monthly_income       DECIMAL(12,2),
    birth_year           INT,
    savings_target_pct   DECIMAL(5,2)  NOT NULL DEFAULT 20,
    liquid_savings       DECIMAL(12,2),
    liquid_savings_as_of DATE,
    currency             VARCHAR(3)    NOT NULL DEFAULT 'INR',
    version              BIGINT        NOT NULL DEFAULT 0,
    updated_at           TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CONSTRAINT pk_user_profile              PRIMARY KEY (id),
    CONSTRAINT ck_user_profile_singleton    CHECK (id = 1),
    CONSTRAINT ck_user_profile_income       CHECK (monthly_income IS NULL OR monthly_income >= 0),
    CONSTRAINT ck_user_profile_target       CHECK (savings_target_pct >= 0 AND savings_target_pct <= 100),
    CONSTRAINT ck_user_profile_birth_year   CHECK (birth_year IS NULL OR birth_year BETWEEN 1900 AND 2100),
    CONSTRAINT ck_user_profile_liquid       CHECK (liquid_savings IS NULL OR liquid_savings >= 0)
);

-- The singleton starts empty (income NULL -> advisor asks the user to add income).
INSERT INTO user_profile (id) VALUES (1) ON CONFLICT (id) DO NOTHING;

CREATE TABLE category_nature (
    category    VARCHAR(40) NOT NULL,
    subcategory VARCHAR(40) NOT NULL DEFAULT '',   -- '' = the category default
    nature      VARCHAR(16) NOT NULL,
    CONSTRAINT pk_category_nature      PRIMARY KEY (category, subcategory),
    CONSTRAINT ck_category_nature      CHECK (nature IN ('essential', 'discretionary'))
);
