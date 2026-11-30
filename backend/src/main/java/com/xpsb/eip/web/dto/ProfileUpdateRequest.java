package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Body of {@code PATCH /api/profile}. The form sends the full editable set; {@code version} is
 * the value the client read (optimistic lock). {@code savingsTargetPct} null = leave unchanged
 * (it's NOT NULL); the nullable fields are set as given (null clears them).
 */
public record ProfileUpdateRequest(
        BigDecimal monthlyIncome,
        Integer birthYear,
        BigDecimal savingsTargetPct,
        BigDecimal liquidSavings,
        LocalDate liquidSavingsAsOf,
        Long version) {
}
