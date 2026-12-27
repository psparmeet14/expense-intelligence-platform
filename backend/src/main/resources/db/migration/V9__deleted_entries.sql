-- V9 · deleted entries (Phase 13.4 part B). A phone that never heard that its expense arrived sends it
-- again, maybe after the owner has deleted it on the Mac. The id is all that's kept, so that the
-- second time can be told from a new expense.
CREATE TABLE deleted_entry (
    txn_id     UUID        NOT NULL,
    deleted_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT pk_deleted_entry PRIMARY KEY (txn_id)
);
