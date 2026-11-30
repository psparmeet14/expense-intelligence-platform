package com.xpsb.eip.service.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Drill-down result for one category+month (spec §3): the detail rows plus the
 * header numbers the panel shows without a second call. Each item carries only
 * the seven allow-listed fields — internal/audit columns never reach this layer.
 * ({@code categorizationStatus} joined in Phase 2.5 so the client can bucket
 * untrusted subcategory labels exactly like the by-subcategory endpoint.)
 */
public record CategoryTransactions(BigDecimal total, long count, List<Item> items) {

    /**
     * {@code lineItems} (Phase 5): the row's confirmed split items, empty for unsplit rows.
     * Presentation-only nesting — the parent {@code amount} stays the financial truth and
     * no aggregate ever sums parents + items together.
     */
    public record Item(
            LocalDate date,
            BigDecimal amount,
            String txnType,
            String subcategory,
            String merchant,
            String description,
            String categorizationStatus,
            List<LineItem> lineItems) {
    }

    public record LineItem(String label, BigDecimal amount, String subcategory) {
    }
}
