package com.xpsb.eip.advisor;

import java.math.BigDecimal;
import java.util.List;

/**
 * "What did I buy, and what was necessary?" — essential vs discretionary totals over the
 * last N complete months, with the per-category split. (Item-level lists stay in the
 * existing drill-down drawer; this view is the essential/discretionary lens.)
 */
public record SpendingRecap(
        int months,
        String from,
        String to,
        BigDecimal essentialTotal,
        BigDecimal discretionaryTotal,
        List<CategoryNatureTotal> byCategory,
        String note) {

    public record CategoryNatureTotal(String category, String nature, BigDecimal total) {
    }
}
