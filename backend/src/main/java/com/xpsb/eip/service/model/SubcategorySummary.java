package com.xpsb.eip.service.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * One (month, category)'s subcategory split — Phase 2.5. {@code total} is the
 * category's own total for the same filters, so {@code sum(items[].total) == total}
 * by construction (the invariant every view obeys: money is re-bucketed, never
 * dropped). A null {@code subcategory} is the "(uncategorized)" bucket, always last.
 */
public record SubcategorySummary(BigDecimal total, List<Item> items) {

    public record Item(String subcategory, BigDecimal total, long txnCount, BigDecimal pctOfCategory) {
    }
}
