package com.xpsb.eip.web.dto;

import java.math.BigDecimal;

/**
 * Body of {@code POST /api/advisor/check}. {@code category} is optional; {@code description}
 * is optional context the UI may pass for the (separate) LLM narration — the verdict itself
 * doesn't use it.
 */
public record AffordabilityRequest(BigDecimal amount, String category, String description) {
}
