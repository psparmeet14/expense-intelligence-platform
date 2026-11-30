-- V1 · baseline — the Phase 0/1 schema, exactly as it stood before AI categorization.
-- On an EXISTING volume (the dev DB created by the old compose init-mount), Flyway
-- baselines at V1 WITHOUT running this (baseline-on-migrate); on a FRESH volume it runs
-- V1 then V2. So this must mirror the pre-AI schema precisely — do not add the
-- categorization_* columns or category_subcategory here (those are V2).

CREATE TABLE transactions (
    txn_id        UUID            NOT NULL DEFAULT gen_random_uuid(),
    txn_date      DATE            NOT NULL,
    amount        DECIMAL(12,2)   NOT NULL,             -- magnitude, always positive
    currency      CHAR(3)         NOT NULL DEFAULT 'INR',
    txn_type      VARCHAR(12)     NOT NULL DEFAULT 'expense', -- expense|income|investment|transfer
    category      VARCHAR(40)     NOT NULL,
    subcategory   VARCHAR(40)     NULL,
    merchant      TEXT            NULL,
    description   TEXT            NULL,                 -- the original remark text
    account       VARCHAR(40)     NULL,                -- card/UPI/cash (mostly null on backfill)
    source        VARCHAR(12)     NOT NULL,            -- manual|email|import (row origin)
    status        VARCHAR(16)     NOT NULL DEFAULT 'confirmed', -- confirmed|pending_review (row confirmation)
    confidence    DECIMAL(3,2)    NOT NULL DEFAULT 1.00,
    raw_ref       VARCHAR(200)    NULL,                -- origin pointer (import path / gmail id)
    dedup_key     VARCHAR(64)     NULL,                -- hash(amount|date|merchant|account)
    created_at    TIMESTAMPTZ     NOT NULL DEFAULT now(),
    updated_at    TIMESTAMPTZ     NOT NULL DEFAULT now(),
    CONSTRAINT pk_transactions PRIMARY KEY (txn_id),
    CONSTRAINT uq_transactions_rawref UNIQUE (raw_ref) -- makes the backfill re-runnable
);
CREATE INDEX ix_txn_date     ON transactions (txn_date);
CREATE INDEX ix_txn_category ON transactions (category, txn_date);
CREATE INDEX ix_txn_dedup    ON transactions (dedup_key);

CREATE TABLE category_budget (
    category        VARCHAR(40)   NOT NULL,
    monthly_budget  DECIMAL(12,2) NOT NULL,
    currency        CHAR(3)       NOT NULL DEFAULT 'INR',
    effective_from  DATE          NOT NULL,
    effective_to    DATE          NULL,                -- NULL = currently active
    CONSTRAINT pk_category_budget PRIMARY KEY (category, effective_from)
);

CREATE TABLE merchant_map (
    merchant_pattern VARCHAR(120) NOT NULL,            -- exact or LIKE pattern
    category         VARCHAR(40)  NOT NULL,
    subcategory      VARCHAR(40)  NULL,
    CONSTRAINT pk_merchant_map PRIMARY KEY (merchant_pattern)
);
