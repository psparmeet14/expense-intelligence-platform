package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;

/** Aggregate projection: one row per month with a single summed total (e.g. income). */
public interface MonthTotal {
    String getYm();
    BigDecimal getTotal();
}
