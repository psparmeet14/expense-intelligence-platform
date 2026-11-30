package com.xpsb.eip.entry;

import java.time.LocalDate;
import java.util.UUID;

/** What POST /api/transactions returns (201): the created row's identity + provenance. */
public record CreatedTransaction(
        UUID id,
        long version,
        String source,
        String rawRef,
        LocalDate date,
        String category,
        String subcategory,
        String merchant,
        String categorizationStatus,
        String categorizationSource) {
}
