package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** GET /api/review/queue payload: every pending_review row, oldest first. */
public record ReviewQueueResponse(int count, List<Item> items) {

    public record Item(
            String id,
            Long version,
            LocalDate date,
            BigDecimal amount,
            String description,
            String category,
            String merchant,
            String subcategory,
            BigDecimal confidence) {
    }
}
