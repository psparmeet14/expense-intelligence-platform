package com.xpsb.eip.web;

import com.xpsb.eip.advisor.AdvisorService;
import com.xpsb.eip.advisor.AffordabilityVerdict;
import com.xpsb.eip.advisor.BudgetHealth;
import com.xpsb.eip.advisor.Insight;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.web.dto.AdvisorHealthResponse;
import com.xpsb.eip.web.dto.AffordabilityRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Phase 7 advisor endpoints — all READ-ONLY (pure-Java verdicts, no tokens), so they fall
 * through to {@code .authenticated()} in SecurityConfig and the demo role can call them. The
 * verdict/figures returned here are the source of truth the UI binds to (not model prose). The
 * optional LLM narration is a separate call to {@code POST /api/query} (rate-limited).
 */
@RestController
@RequestMapping("/api/advisor")
public class AdvisorController {

    private final AdvisorService advisor;

    public AdvisorController(AdvisorService advisor) {
        this.advisor = advisor;
    }

    @PostMapping("/check")
    public AffordabilityVerdict check(@RequestBody AffordabilityRequest request) {
        if (request == null || request.amount() == null || request.amount().signum() <= 0) {
            throw new BadRequestException("amount must be a positive number");
        }
        try {
            return advisor.affordability(request.amount(), request.category(), request.setAsideId());
        } catch (IllegalArgumentException e) {
            throw new UnprocessableException(e.getMessage());
        }
    }

    @GetMapping("/health")
    public AdvisorHealthResponse health() {
        return new AdvisorHealthResponse(advisor.savingsHealth(), advisor.spendingRecap(6, null));
    }

    @GetMapping("/budget")
    public BudgetHealth budget(@RequestParam(required = false) String month) {
        return advisor.budgetHealth(parseMonth(month));
    }

    @GetMapping("/insights")
    public List<Insight> insights(@RequestParam(required = false) String month) {
        return advisor.monthlyInsights(parseMonth(month));
    }

    private static YearMonth parseMonth(String month) {
        if (month == null || month.isBlank()) {
            return null;
        }
        try {
            return YearMonth.parse(month.trim());
        } catch (DateTimeParseException e) {
            throw new BadRequestException("month must be in YYYY-MM form; got '" + month + "'");
        }
    }
}
