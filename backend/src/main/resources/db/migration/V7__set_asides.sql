-- V7 · set-asides and commitments (Phase 13.3).
--
-- A set-aside is money put aside each month for a big purchase or a yearly bill. Its monthly
-- amount is date-versioned like category_budget and salary: a row applies from effective_from
-- through effective_to (NULL = still active). Its balance is worked out, never stored: every
-- month's amount since it started, minus what was paid from it (transactions.set_aside_id).
-- Closing one (closed_on = the first of the month it was closed) stops amounts from that month.
CREATE TABLE set_aside (
    id         BIGINT        GENERATED ALWAYS AS IDENTITY,
    name       VARCHAR(60)   NOT NULL,
    target     DECIMAL(12,2) NULL,
    started_on DATE          NOT NULL,
    closed_on  DATE          NULL,
    created_at TIMESTAMPTZ   NOT NULL DEFAULT now(),
    version    BIGINT        NOT NULL DEFAULT 0,
    CONSTRAINT pk_set_aside        PRIMARY KEY (id),
    CONSTRAINT ck_set_aside_name   CHECK (length(btrim(name)) > 0),
    CONSTRAINT ck_set_aside_target CHECK (target IS NULL OR target > 0),
    CONSTRAINT ck_set_aside_months CHECK (closed_on IS NULL OR closed_on >= started_on)
);

CREATE TABLE set_aside_amount (
    id             BIGINT        GENERATED ALWAYS AS IDENTITY,
    set_aside_id   BIGINT        NOT NULL,
    effective_from DATE          NOT NULL,
    monthly_amount DECIMAL(12,2) NOT NULL,
    effective_to   DATE          NULL,
    CONSTRAINT pk_set_aside_amount        PRIMARY KEY (id),
    CONSTRAINT fk_set_aside_amount_owner  FOREIGN KEY (set_aside_id) REFERENCES set_aside (id) ON DELETE CASCADE,
    CONSTRAINT uq_set_aside_amount_from   UNIQUE (set_aside_id, effective_from),
    CONSTRAINT ck_set_aside_amount_amount CHECK (monthly_amount > 0),
    CONSTRAINT ck_set_aside_amount_range  CHECK (effective_to IS NULL OR effective_to >= effective_from)
);

-- An expense paid from a set-aside draws its balance down instead of the month's flexible money.
ALTER TABLE transactions
    ADD COLUMN set_aside_id BIGINT NULL
        CONSTRAINT fk_transactions_set_aside REFERENCES set_aside (id) ON DELETE SET NULL;
CREATE INDEX ix_transactions_set_aside ON transactions (set_aside_id) WHERE set_aside_id IS NOT NULL;

-- Until the owner saves Plan's monthly commitments once, Home asks for them instead of showing
-- a figure: the seeded Bills and Investment budgets alone would leave rent out.
ALTER TABLE user_profile ADD COLUMN commitments_set BOOLEAN NOT NULL DEFAULT FALSE;
