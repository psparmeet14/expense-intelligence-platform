package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;

/** Aggregate projection: one row per category for a month. Never a full entity list. */
public interface CategoryTotal {
    String getCategory();
    BigDecimal getTotal();
    long getTxnCount();
}
