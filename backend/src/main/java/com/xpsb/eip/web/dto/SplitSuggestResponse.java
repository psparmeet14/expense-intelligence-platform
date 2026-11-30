package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * POST /api/split/suggest result (Phase 5 fast-follow): the proposed items as the description
 * states them. Empty when the row isn't a multi-item shape or no extractor is wired. Read-only.
 */
public record SplitSuggestResponse(List<Item> items) {

    public record Item(String label, BigDecimal amount, String subcategory) {
    }
}
