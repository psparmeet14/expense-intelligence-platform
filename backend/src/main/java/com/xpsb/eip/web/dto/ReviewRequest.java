package com.xpsb.eip.web.dto;

import com.xpsb.eip.review.ReviewAction;

/**
 * PATCH /api/transactions/{id}/categorization body. {@code category} exists only so the
 * server can reject an attempted change (400) — it is never applied.
 */
public record ReviewRequest(
        ReviewAction action,
        Long version,
        String merchant,
        String subcategory,
        String category) {
}
