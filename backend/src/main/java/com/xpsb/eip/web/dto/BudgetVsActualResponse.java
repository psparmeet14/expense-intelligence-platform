package com.xpsb.eip.web.dto;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.GoalType;

import java.math.BigDecimal;
import java.util.List;

/**
 * Wire shape of GET /api/summary/budget-vs-actual (spec §3 + §1.1 run-rate).
 *
 * The envelope's {@code partialMonth}/{@code daysElapsed}/{@code daysInMonth} and
 * each item's {@code projected*} fields carry the committed-aware month-end
 * projection. For a complete month {@code partialMonth=false} and the projection
 * equals the actual. {@code actual}/{@code status}/{@code delta}/{@code pctUsed}
 * are always actual-to-date; the UI shows both.
 */
public record BudgetVsActualResponse(
        String month,
        String currency,
        boolean partialMonth,
        int daysElapsed,
        int daysInMonth,
        List<Item> items) {

    public record Item(
            String category,
            BigDecimal budget,
            BigDecimal actual,
            BigDecimal delta,
            BigDecimal pctUsed,
            GoalType goalType,
            BudgetStatus status,
            BigDecimal projectedActual,
            BigDecimal projectedPctUsed,
            BudgetStatus projectedStatus) {
    }
}
