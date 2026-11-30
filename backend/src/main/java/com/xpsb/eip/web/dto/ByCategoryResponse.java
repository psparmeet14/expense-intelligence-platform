package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.util.List;

/** Wire shape of GET /api/summary/by-category — mirrors spec §3 exactly. */
public record ByCategoryResponse(String month, String currency, BigDecimal totalSpent, List<Item> items) {

    public record Item(String category, BigDecimal total, long txnCount, BigDecimal pctOfTotal) {
    }
}
