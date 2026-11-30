package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * POST /api/categorization/suggest body. Only {@code description} drives v1; {@code amount}
 * and {@code date} are accepted for forward-compat (amount-band / seasonal hints) but not
 * yet used. Read-only — this endpoint never writes.
 */
public record SuggestRequest(String description, BigDecimal amount, LocalDate date) {
}
