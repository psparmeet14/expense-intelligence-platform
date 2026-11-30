-- Expense Intelligence Platform — Phase 0 schema (Section 1 of the spec).
-- Dialect: SQL Server (T-SQL). Postgres equivalents noted inline.
--   UNIQUEIDENTIFIER -> UUID            NEWID()          -> gen_random_uuid()
--   NVARCHAR         -> TEXT            SYSUTCDATETIME() -> now()
--   DATETIME2        -> TIMESTAMPTZ

CREATE TABLE transactions (
    txn_id        UNIQUEIDENTIFIER NOT NULL DEFAULT NEWID(),
    txn_date      DATE             NOT NULL,
    amount        DECIMAL(12,2)    NOT NULL,            -- magnitude, always positive
    currency      CHAR(3)          NOT NULL DEFAULT 'INR',
    txn_type      VARCHAR(12)      NOT NULL DEFAULT 'expense', -- expense|income|investment|transfer
    category      VARCHAR(40)      NOT NULL,
    subcategory   VARCHAR(40)      NULL,
    merchant      NVARCHAR(120)    NULL,
    description   NVARCHAR(500)    NULL,                -- the original remark text
    account       VARCHAR(40)      NULL,               -- card/UPI/cash (mostly null on backfill)
    source        VARCHAR(12)      NOT NULL,            -- manual|email|import
    status        VARCHAR(16)      NOT NULL DEFAULT 'confirmed', -- confirmed|pending_review
    confidence    DECIMAL(3,2)     NOT NULL DEFAULT 1.00,
    raw_ref       VARCHAR(200)     NULL,               -- origin pointer (import path / gmail id)
    dedup_key     VARCHAR(64)      NULL,               -- hash(amount|date|merchant|account)
    created_at    DATETIME2        NOT NULL DEFAULT SYSUTCDATETIME(),
    updated_at    DATETIME2        NOT NULL DEFAULT SYSUTCDATETIME(),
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

-- Forward-looking (Phase 2 categorization). Defined now so the schema stays coherent.
CREATE TABLE merchant_map (
    merchant_pattern VARCHAR(120) NOT NULL,            -- exact or LIKE pattern
    category         VARCHAR(40)  NOT NULL,
    subcategory      VARCHAR(40)  NULL,
    CONSTRAINT pk_merchant_map PRIMARY KEY (merchant_pattern)
);
