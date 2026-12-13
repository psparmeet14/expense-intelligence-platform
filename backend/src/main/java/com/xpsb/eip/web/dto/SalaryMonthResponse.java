package com.xpsb.eip.web.dto;

import com.xpsb.eip.salary.SalaryMonthService;

import java.math.BigDecimal;
import java.util.List;

/**
 * {@code GET /api/salary/month?month=YYYY-MM} (Phase 12) — the Overview's salary card. See
 * SalaryMonthService for every figure's definition; the client only formats them.
 */
public record SalaryMonthResponse(String month, boolean current, String currency, BigDecimal salary,
                                  BigDecimal spent, BigDecimal invested, BigDecimal left,
                                  BigDecimal kept, BigDecimal keptPct, BigDecimal savingsTargetPct, Integer daysLeft, Integer daysInMonth,
                                  BigDecimal committed, List<SalaryMonthService.Committed> committedItems,
                                  BigDecimal spendable, BigDecimal perDay, BigDecimal typicalMonth, BigDecimal projectedLeft,
                                  String lastEntry, Integer behindDays, boolean behind) {

    public static SalaryMonthResponse of(SalaryMonthService.MonthView v) {
        return new SalaryMonthResponse(v.month().toString(), v.current(), "INR", v.salary(), v.spent(),
                v.invested(), v.left(), v.kept(), v.keptPct(), v.savingsTargetPct(), v.daysLeft(), v.daysInMonth(),
                v.committed(), v.committedItems(), v.spendable(), v.perDay(), v.typicalMonth(), v.projectedLeft(),
                v.lastEntry() == null ? null : v.lastEntry().toString(), v.behindDays(), v.behind());
    }
}
