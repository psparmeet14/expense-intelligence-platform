package com.xpsb.eip.web;

import com.xpsb.eip.salary.SalaryMonthService;
import com.xpsb.eip.salary.SalaryService;
import com.xpsb.eip.web.dto.SalaryMonthResponse;
import com.xpsb.eip.web.dto.SalaryResponse;
import com.xpsb.eip.web.dto.SalaryUpdateRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/**
 * Salary (Phase 12). GET endpoints are demo-readable (the demo holds a synthetic salary); PUT is
 * owner-only (see SecurityConfig) and applies from the current month onward unless
 * {@code allMonths} — see SalaryService.
 */
@RestController
@RequestMapping("/api/salary")
public class SalaryController {

    private final SalaryService salary;
    private final SalaryMonthService months;

    public SalaryController(SalaryService salary, SalaryMonthService months) {
        this.salary = salary;
        this.months = months;
    }

    @GetMapping
    public SalaryResponse get() {
        return SalaryResponse.of(salary.current());
    }

    @PutMapping
    public SalaryResponse update(@RequestBody SalaryUpdateRequest request) {
        return SalaryResponse.of(salary.set(request.salary(), Boolean.TRUE.equals(request.allMonths())));
    }

    /** The Overview's salary card for one month: what's left, and for the current month what's spendable. */
    @GetMapping("/month")
    public SalaryMonthResponse month(@RequestParam(value = "month", required = false) YearMonth month) {
        // No month: the server's current month. Home asks this way, because the server's clock
        // (UTC on the demo) decides what "this month" is, not the browser's.
        return SalaryMonthResponse.of(months.month(month == null ? months.currentMonth() : month));
    }
}
