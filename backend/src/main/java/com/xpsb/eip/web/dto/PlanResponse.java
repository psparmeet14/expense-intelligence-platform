package com.xpsb.eip.web.dto;

import com.xpsb.eip.plan.FlexibleMoneyService;

import java.math.BigDecimal;

/**
 * {@code GET /api/plan} (Phase 13.3): Plan's summary line — salary − commitments − set-asides =
 * flexible money, what the plan keeps against the savings target, and whether the everyday
 * budgets fit. See FlexibleMoneyService.PlanSummary.
 */
public record PlanResponse(String month, String currency, BigDecimal salary, boolean commitmentsSet,
                           BigDecimal commitments, BigDecimal setAsides, BigDecimal flexible, BigDecimal flexiblePerDay,
                           BigDecimal keeps, BigDecimal keepsPct, BigDecimal savingsTargetPct,
                           BigDecimal everydayBudgets, BigDecimal everydayOver) {

    public static PlanResponse of(FlexibleMoneyService.PlanSummary p) {
        return new PlanResponse(p.month().toString(), "INR", p.salary(), p.commitmentsSet(), p.commitments(),
                p.setAsides(), p.flexible(), p.flexiblePerDay(), p.keeps(), p.keepsPct(), p.savingsTargetPct(),
                p.everydayBudgets(), p.everydayOver());
    }
}
