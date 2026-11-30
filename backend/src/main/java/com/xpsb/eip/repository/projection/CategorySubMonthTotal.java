package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;

/**
 * Aggregate projection: per (month, category, subcategory) expense total. The advisor
 * classifies each into essential/discretionary via category_nature and sums per month.
 * Subcategory arrives as '' when the row had none (COALESCE in the query).
 */
public interface CategorySubMonthTotal {
    String getYm();
    String getCategory();
    String getSubcategory();
    BigDecimal getTotal();
}
