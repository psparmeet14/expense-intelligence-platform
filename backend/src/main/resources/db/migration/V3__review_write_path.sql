-- V3 · review write path (Phase 2 Task 3) — the app's first mutable endpoint.
--
-- transactions.version: JPA @Version optimistic-locking counter. The review UI sends
-- the version it read; a stale edit gets 409 instead of silently clobbering. BIGINT
-- DEFAULT 0 so all existing rows start at version 0.
--
-- merchant_map.merchant: the canonical merchant name a LEARNED rule carries (upserted
-- when a human CONFIRMs a review row). merchant_pattern stays the LIKE match key; the
-- curated-file rules are match-only (merchant NULL). Rule hits write this merchant to
-- the transaction so sibling rows inherit the confirmed name, not just the subcategory.
--
-- HUMAN_CONFIRMED (categorization_status) and HUMAN (categorization_source) are new
-- VALUES in existing varchar columns — no DDL needed; noted here for the record.

ALTER TABLE transactions
    ADD COLUMN version BIGINT NOT NULL DEFAULT 0;

ALTER TABLE merchant_map
    ADD COLUMN merchant VARCHAR(120);
