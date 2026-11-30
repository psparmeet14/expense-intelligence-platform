package com.xpsb.eip.web.dto;

import com.xpsb.eip.domain.UserProfile;

import java.math.BigDecimal;
import java.time.LocalDate;

/** The profile as returned by GET /api/profile. {@code version} feeds the optimistic-lock PATCH. */
public record ProfileResponse(
        BigDecimal monthlyIncome,
        Integer birthYear,
        BigDecimal savingsTargetPct,
        BigDecimal liquidSavings,
        LocalDate liquidSavingsAsOf,
        String currency,
        long version) {

    public static ProfileResponse of(UserProfile p) {
        return new ProfileResponse(p.getMonthlyIncome(), p.getBirthYear(), p.getSavingsTargetPct(),
                p.getLiquidSavings(), p.getLiquidSavingsAsOf(), p.getCurrency(), p.getVersion());
    }
}
