package com.xpsb.eip.advisor;

import java.math.BigDecimal;

/**
 * "Can I afford this?" — the verdict plus every figure that produced it, so the answer
 * is auditable and the UI can show the arithmetic (not just the model's prose).
 */
public record AffordabilityVerdict(
        Band band,
        BigDecimal amount,
        String category,                       // nullable — the check works without one
        BigDecimal incomeUsed,
        BigDecimal savingsTargetMonthly,
        BigDecimal essentialAvgMonthly,
        BigDecimal discretionaryBudgetMonthly, // income − essentials − savings target
        BigDecimal discretionarySpentThisMonth,
        BigDecimal roomBefore,
        BigDecimal roomAfter,
        BigDecimal categoryBudget,             // nullable (unbudgeted / no category)
        BigDecimal categoryActual,             // nullable
        BigDecimal categoryRoom,               // nullable
        int similarMonths,                     // months in the last 3 with spend in this category
        BigDecimal similarTotal,               // total spent in this category over the last 3 months
        boolean affordableNextMonth,           // a fresh month's room would cover it
        String note) {
}
