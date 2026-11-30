package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;

/**
 * Aggregate projection: one row per (month, category) over a range — the input to the
 * category-averages math (Phase 3.2). Months/categories with no spend are simply absent;
 * the service zero-fills them (a zero-spend month is a real data point).
 */
public interface CategoryMonthTotal {
    String getYm();
    String getCategory();
    BigDecimal getTotal();
}
