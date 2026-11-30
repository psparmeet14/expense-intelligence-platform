package com.xpsb.eip.web.dto;

import java.math.BigDecimal;

/** Updated categorization slice returned by the review PATCH (includes the new version). */
public record ReviewResponse(
        String id,
        Long version,
        String category,
        String merchant,
        String subcategory,
        String categorizationStatus,
        String categorizationSource,
        BigDecimal categorizationConfidence) {
}
