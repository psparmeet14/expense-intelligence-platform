package com.xpsb.eip.advisor;

import java.math.BigDecimal;

/**
 * "Am I saving enough?" — actual savings rate vs the target and an age rule of thumb.
 * Investments count as savings (locked design). Phase 13.1: the rate is the share of salary
 * kept over the last {@code windowMonths} complete months, Σ(salary − spent) ÷ Σ salary with
 * each month's own salary — the salary card's definition, aggregated.
 * Benchmarks are stated as guidelines; {@code note} carries the standing disclaimer.
 */
public record SavingsHealth(
        boolean profileComplete,
        BigDecimal incomeUsed,
        BigDecimal avgMonthlyExpense,
        BigDecimal actualSavingsRatePct,
        Integer windowMonths,              // complete months the rate covers; null when incomplete
        BigDecimal targetSavingsRatePct,
        Integer age,                       // nullable — no birth year on file
        String ageBracket,                 // nullable
        BigDecimal benchmarkRatePct,       // nullable — the rule of thumb for that bracket
        BigDecimal essentialAvgMonthly,
        BigDecimal emergencyFundMonths,    // nullable — liquid savings ÷ essential avg
        String note) {
}
