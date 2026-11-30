package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;

/**
 * Aggregate projection: one row per subcategory bucket within a (month, category).
 * {@code getSubcategory()} is null for the "(uncategorized)" bucket — rows whose label
 * isn't trusted (pending/rejected/never-enriched) or genuinely has none (Rent).
 */
public interface SubcategoryTotal {
    String getSubcategory();
    BigDecimal getTotal();
    long getTxnCount();
}
