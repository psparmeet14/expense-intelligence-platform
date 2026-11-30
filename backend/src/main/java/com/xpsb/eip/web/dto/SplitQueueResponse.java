package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * GET /api/splits/queue (Phase 5): parents whose proposed split failed the exact-sum gate,
 * each with the machine's proposal. Exposes id + version — the write path's addressing
 * needs them, same deliberate surface as the categorization review queue.
 */
public record SplitQueueResponse(int count, List<Entry> items) {

    public record Entry(
            String txnId,
            Long version,
            LocalDate date,
            BigDecimal amount,
            String category,
            String description,
            List<ProposedItem> proposedItems) {
    }

    public record ProposedItem(String label, BigDecimal amount, String subcategory) {
    }
}
