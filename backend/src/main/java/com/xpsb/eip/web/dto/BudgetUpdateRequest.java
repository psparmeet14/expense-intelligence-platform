package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Body of {@code PUT /api/budgets} (Phase 10). Only the listed categories change, from the
 * current month on; {@code budget} null removes that category's budget.
 */
public record BudgetUpdateRequest(List<Item> budgets) {

    public record Item(String category, BigDecimal budget) {}
}
