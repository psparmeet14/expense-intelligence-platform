package com.xpsb.eip.service.model;

import java.math.BigDecimal;
import java.util.List;

/** Category breakdown for one month (spec §3 View 1). Expense flow only. */
public record CategorySummary(BigDecimal totalSpent, List<Item> items) {

    /** pctOfTotal = share of the month's expense total, 1dp, computed in the service. */
    public record Item(String category, BigDecimal total, long txnCount, BigDecimal pctOfTotal) {
    }
}
