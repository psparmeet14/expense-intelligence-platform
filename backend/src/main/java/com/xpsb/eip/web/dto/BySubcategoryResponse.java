package com.xpsb.eip.web.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.util.List;

/**
 * Wire shape of GET /api/summary/by-subcategory — Phase 2.5 spec §3. A null
 * {@code subcategory} is the "(uncategorized)" bucket and is serialized (not dropped)
 * so the client can render and filter it.
 */
public record BySubcategoryResponse(
        String month,
        String category,
        @JsonInclude(JsonInclude.Include.ALWAYS) String txnType,
        String currency,
        BigDecimal total,
        List<Item> items) {

    public record Item(
            @JsonInclude(JsonInclude.Include.ALWAYS) String subcategory,
            BigDecimal total,
            long txnCount,
            BigDecimal pctOfCategory) {
    }
}
