package com.xpsb.eip.web.dto;

import java.math.BigDecimal;

/**
 * Body of {@code POST /api/advisor/check}. {@code category} is optional; {@code description}
 * is optional context the UI may pass for the (separate) LLM narration — the verdict itself
 * doesn't use it. {@code setAsideId} (Phase 13.3, optional): pay from that set-aside.
 */
public record AffordabilityRequest(BigDecimal amount, String category, String description, Long setAsideId) {
}
