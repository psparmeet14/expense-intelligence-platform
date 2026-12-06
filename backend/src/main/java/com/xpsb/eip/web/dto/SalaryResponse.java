package com.xpsb.eip.web.dto;

import com.xpsb.eip.salary.SalaryService;

import java.math.BigDecimal;
import java.time.YearMonth;

/**
 * {@code GET/PUT /api/salary} (Phase 12): the salary in effect in {@code month} (the current
 * month, where a change takes effect) and the YYYY-MM it applies from; both null when unset.
 */
public record SalaryResponse(String month, String currency, BigDecimal salary, String since) {

    public static SalaryResponse of(SalaryService.Setting s) {
        return new SalaryResponse(s.month().toString(), "INR", s.salary(),
                s.since() == null ? null : YearMonth.from(s.since()).toString());
    }
}
