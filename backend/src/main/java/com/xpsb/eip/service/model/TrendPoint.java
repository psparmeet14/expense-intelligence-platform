package com.xpsb.eip.service.model;

import java.math.BigDecimal;

/** One month on the trend chart: consumption vs investment (spec §3 View 3). */
public record TrendPoint(String month, BigDecimal totalSpent, BigDecimal totalInvested) {
}
