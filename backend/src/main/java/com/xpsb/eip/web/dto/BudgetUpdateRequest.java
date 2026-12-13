package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * Body of {@code PUT /api/budgets} (Phase 10). Only the listed categories change, from the
 * current month on; {@code budget} null removes that category's budget. {@code commitments}
 * true (Phase 13.3): Plan's monthly commitments section is saving, so they now count as set.
 */
public record BudgetUpdateRequest(List<Item> budgets, Boolean commitments) {

    public record Item(String category, BigDecimal budget) {}
}
