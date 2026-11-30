package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;

/** Aggregate projection: one row per (month, flow) for the trend range. */
public interface MonthFlowTotal {
    String getYm();
    String getFlow();          // 'expense' | 'investment'
    BigDecimal getTotal();
}
