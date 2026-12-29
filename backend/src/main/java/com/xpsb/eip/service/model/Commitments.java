package com.xpsb.eip.service.model;

import com.xpsb.eip.categorization.Categories;

import java.math.BigDecimal;
import java.util.List;

/**
 * A month's commitments together (Phase 14): what they come to, and how much of that is paid. Each counts
 * as paid up to its own amount, so one that went over can't hide another that isn't paid.
 */
public record Commitments(BigDecimal total, BigDecimal paid) {

    /** Null when no fixed category has a budget. */
    public static Commitments of(List<BudgetVsActualItem> items) {
        List<BudgetVsActualItem> fixed = items.stream().filter(i -> Categories.FIXED.contains(i.category())).toList();
        if (fixed.isEmpty()) {
            return null;
        }
        return new Commitments(
                fixed.stream().map(BudgetVsActualItem::budget).reduce(BigDecimal.ZERO, BigDecimal::add),
                fixed.stream().map(i -> i.actual().min(i.budget())).reduce(BigDecimal.ZERO, BigDecimal::add));
    }
}
