package com.xpsb.eip.service.model;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.GoalType;

import java.math.BigDecimal;

/**
 * One budget line, fully derived (spec §3 View 2 item + §1.1 run-rate).
 *
 * {@code actual}/{@code status}/{@code delta}/{@code pctUsed} are always
 * actual-to-date. The {@code projected*} fields carry the committed-aware
 * month-end projection: for the in-progress month, fixed categories project to
 * their full recorded amount and variable categories extrapolate the to-date
 * pace; for a complete month projection == actual.
 *
 * Phase 13.3 review: spending paid from a set-aside is left out of {@code actual} and the
 * projection — it was planned for, so it isn't overspending. {@code fromSetAsides} says how much
 * was left out, so the bar still adds up with Activity.
 *
 * Sign convention for {@code delta}: negative = bad, positive = good.
 *   cap    → budget − actual  (money left; negative means overspent)
 *   target → actual − budget  (surplus; negative means short of target)
 */
public record BudgetVsActualItem(
        String category,
        BigDecimal budget,
        BigDecimal actual,
        BigDecimal delta,
        BigDecimal pctUsed,
        GoalType goalType,
        BudgetStatus status,
        BigDecimal projectedActual,
        BigDecimal projectedPctUsed,
        BudgetStatus projectedStatus,
        BigDecimal fromSetAsides) {

    /** An item with nothing paid from set-asides. */
    public BudgetVsActualItem(String category, BigDecimal budget, BigDecimal actual, BigDecimal delta,
                              BigDecimal pctUsed, GoalType goalType, BudgetStatus status,
                              BigDecimal projectedActual, BigDecimal projectedPctUsed, BudgetStatus projectedStatus) {
        this(category, budget, actual, delta, pctUsed, goalType, status, projectedActual, projectedPctUsed,
                projectedStatus, BigDecimal.ZERO.setScale(2));
    }
}
