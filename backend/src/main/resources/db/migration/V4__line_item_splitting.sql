-- V4 · tier-2 line-item splitting (Phase 5).
--
-- transaction_items: child rows extracted from multi-item description cells
-- ("lunch (30) + tea (30)"). The PARENT row is never mutated — items are additive,
-- and reconciliation (parent-based) is untouched by construction. ON DELETE CASCADE
-- keeps the loader's --replace-month safe: re-loading a month deletes import parents
-- and their items vanish with them (the split batch re-proposes after reload).
--
-- The correctness oracle is arithmetic, not model confidence: a split is only
-- AUTO_CONFIRMED when SUM(items.amount) equals the parent amount exactly. Anything
-- else lands PENDING_REVIEW with the proposal attached.
--
--   item  status: AUTO_CONFIRMED | HUMAN_CONFIRMED | PENDING_REVIEW | REJECTED
--   item  source: LLM | HUMAN
--   parent split_status: NULL (unexamined) | NOT_SPLITTABLE (single-item shape or
--   machine couldn't split) | AUTO_CONFIRMED | PENDING_REVIEW | HUMAN_CONFIRMED |
--   REJECTED (human said don't split — sticky, survives --refresh like HUMAN_CONFIRMED).

CREATE TABLE transaction_items (
    item_id     BIGSERIAL PRIMARY KEY,
    txn_id      UUID NOT NULL REFERENCES transactions (txn_id) ON DELETE CASCADE,
    label       TEXT NOT NULL,
    amount      NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    subcategory TEXT,                     -- validated in service against the PARENT's category
    source      VARCHAR(16) NOT NULL,     -- LLM | HUMAN
    status      VARCHAR(24) NOT NULL,     -- see header
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_items_txn ON transaction_items (txn_id);

ALTER TABLE transactions
    ADD COLUMN split_status VARCHAR(24);  -- NULL = not yet examined by the split batch
