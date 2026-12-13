package com.xpsb.eip.advisor;

import java.math.BigDecimal;
import java.util.List;

/**
 * "Where should I cut?" — per-category budget status with drift vs typical and, for
 * over-budget categories, the top contributing subcategories as the evidence.
 */
public record BudgetHealth(String month, List<CategoryStatus> categories, String note) {

    public record CategoryStatus(
            String category,
            String status,                 // UNDER | OVER | MET | SHORT (projected for partial months)
            BigDecimal actual,
            BigDecimal budget,
            BigDecimal projected,
            BigDecimal avg12,              // 12-month monthly average (not the Budgets page's typical month)
            BigDecimal driftPct,           // nullable — actual vs avg12, % (positive = above)
            List<TopContributor> topContributors) {
    }

    public record TopContributor(String subcategory, BigDecimal amount) {
    }
}
