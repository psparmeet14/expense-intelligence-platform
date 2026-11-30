package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Wire shape of GET /api/transactions (spec §3). `TransactionView` is the
 * deliberate field allow-list — exactly seven fields, never a SELECT * of the
 * row. Internal/audit columns (txn_id, raw_ref, source, confidence, created_at)
 * are intentionally absent; see SummaryController/TransactionController tests.
 * `categorizationStatus` joined in Phase 2.5: the drawer buckets untrusted
 * subcategory labels client-side exactly like the by-subcategory endpoint.
 */
public record TransactionsResponse(
        String month,
        String category,
        String currency,
        BigDecimal total,
        long count,
        List<TransactionView> items) {

    public record TransactionView(
            LocalDate date,
            BigDecimal amount,
            String txnType,
            String subcategory,
            String merchant,
            String description,
            String categorizationStatus,
            List<ItemView> items) {
    }

    /**
     * A confirmed line item of a split row (Phase 5) — presentation-only nesting under the
     * parent. The parent {@code amount} stays the financial truth; empty = row isn't split.
     */
    public record ItemView(String label, BigDecimal amount, String subcategory) {
    }
}
