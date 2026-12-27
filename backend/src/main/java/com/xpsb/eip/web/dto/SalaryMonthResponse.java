package com.xpsb.eip.web.dto;

import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.salary.SalaryMonthService;
import com.xpsb.eip.setaside.SetAsideService;

import java.math.BigDecimal;
import java.util.List;

/**
 * {@code GET /api/salary/month?month=YYYY-MM} (Phase 12) — the salary card and Home's safe to
 * spend. See SalaryMonthService and FlexibleMoneyService for every figure's definition; the
 * client only formats them. Items: commitments {@code {category, amount, paid}}, what went above one
 * ({@code overCommitments}) {@code {category, amount}}, set-asides and
 * what was paid from them {@code {id, name, amount}}.
 */
public record SalaryMonthResponse(String month, boolean current, String currency, BigDecimal salary,
                                  BigDecimal spent, BigDecimal invested, BigDecimal left,
                                  BigDecimal kept, BigDecimal keptPct, BigDecimal savingsTargetPct,
                                  Integer daysLeft, Integer daysInMonth, Boolean commitmentsSet,
                                  BigDecimal commitments, List<FlexibleMoneyService.Commitment> commitmentItems,
                                  BigDecimal setAsides, List<SetAsideService.Line> setAsideItems,
                                  BigDecimal paidFromSetAsides, List<SetAsideService.Line> paidFromItems,
                                  BigDecimal flexible, BigDecimal everydaySpent,
                                  List<FlexibleMoneyService.Over> overCommitments, BigDecimal flexibleLeft,
                                  BigDecimal perDay, BigDecimal typicalMonth, BigDecimal projectedLeft,
                                  String lastEntry, Integer behindDays, boolean behind) {

    public static SalaryMonthResponse of(SalaryMonthService.MonthView v) {
        return new SalaryMonthResponse(v.month().toString(), v.current(), "INR", v.salary(), v.spent(),
                v.invested(), v.left(), v.kept(), v.keptPct(), v.savingsTargetPct(), v.daysLeft(), v.daysInMonth(),
                v.commitmentsSet(), v.commitments(), v.commitmentItems(), v.setAsides(), v.setAsideItems(),
                v.paidFromSetAsides(), v.paidFromItems(), v.flexible(), v.everydaySpent(),
                v.overCommitments(), v.flexibleLeft(), v.perDay(), v.typicalMonth(), v.projectedLeft(),
                v.lastEntry() == null ? null : v.lastEntry().toString(), v.behindDays(), v.behind());
    }
}
