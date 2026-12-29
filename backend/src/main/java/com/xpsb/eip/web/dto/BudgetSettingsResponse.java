package com.xpsb.eip.web.dto;

import com.xpsb.eip.budget.BudgetService;
import com.xpsb.eip.domain.GoalType;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

/**
 * {@code GET/PUT /api/budgets} (Phase 10): every category's budget in effect in {@code month}
 * (the current month, which is also where a change takes effect). {@code budget} and
 * {@code since} (YYYY-MM the value applies from) are null when the category has no budget.
 * {@code commitmentsTotal} and {@code everydayTotal} (Phase 14): what the two lists on Plan come to.
 */
public record BudgetSettingsResponse(String month, String currency, List<Item> items, boolean commitmentsSet,
                                     BigDecimal commitmentsTotal, BigDecimal everydayTotal) {

    /**
     * {@code typical}: the category's typical month (median of the last 6 complete months), null
     * without history. {@code suggested}: what "Fill with my typical" puts in the box — the
     * typical month rounded up to the next ₹500; spending budgets only, else null.
     * {@code commitment}: one of the five fixed categories, shown under monthly commitments.
     */
    public record Item(String category, GoalType goalType, BigDecimal budget, String since, BigDecimal typical,
                       BigDecimal suggested, boolean commitment) {}

    public static BudgetSettingsResponse of(BudgetService.Settings settings) {
        return new BudgetSettingsResponse(settings.month().toString(), "INR", settings.items().stream()
                .map(s -> new Item(s.category(), s.goalType(), s.budget(),
                        s.since() == null ? null : YearMonth.from(s.since()).toString(), s.typical(), s.suggested(),
                        s.commitment()))
                .toList(), settings.commitmentsSet(), total(settings, true), total(settings, false));
    }

    private static BigDecimal total(BudgetService.Settings settings, boolean commitments) {
        return settings.items().stream().filter(s -> s.commitment() == commitments && s.budget() != null)
                .map(BudgetService.Setting::budget).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
