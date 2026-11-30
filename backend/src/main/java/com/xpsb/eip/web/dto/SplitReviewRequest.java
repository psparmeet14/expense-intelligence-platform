package com.xpsb.eip.web.dto;

import com.xpsb.eip.review.ReviewAction;

import java.math.BigDecimal;
import java.util.List;

/**
 * PATCH /api/transactions/{id}/split body (Phase 5). CONFIRM carries the (possibly edited)
 * items — the server enforces the zero-balance rule (items must sum to the row amount
 * exactly); REJECT carries none and is sticky. {@code version} = the optimistic-lock value
 * the client read from the queue.
 */
public record SplitReviewRequest(ReviewAction action, Long version, List<Item> items) {

    public record Item(String label, BigDecimal amount, String subcategory) {
    }
}
