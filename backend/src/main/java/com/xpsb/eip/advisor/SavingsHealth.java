package com.xpsb.eip.advisor;

import java.math.BigDecimal;

/**
 * "Am I saving enough?" — actual savings rate vs the target and an age rule of thumb.
 * Investments count as savings (locked design), so the rate is (income − expense)/income.
 * Benchmarks are stated as guidelines; {@code note} carries the standing disclaimer.
 */
public record SavingsHealth(
        boolean profileComplete,
        BigDecimal incomeUsed,
        BigDecimal avgMonthlyExpense,
        BigDecimal actualSavingsRatePct,
        BigDecimal targetSavingsRatePct,
        Integer age,                       // nullable — no birth year on file
        String ageBracket,                 // nullable
        BigDecimal benchmarkRatePct,       // nullable — the rule of thumb for that bracket
        BigDecimal essentialAvgMonthly,
        BigDecimal emergencyFundMonths,    // nullable — liquid savings ÷ essential avg
        String note) {
}
