package com.xpsb.eip.categorization;

import java.math.BigDecimal;

/**
 * One live categorization suggestion (Phase 3): a candidate top-level {@code category},
 * an optional {@code subcategory} (only rule hits carry one; the LLM ranks categories
 * only), and a {@code confidence}. Suggest-only — never written until the human confirms
 * it through {@code POST /api/transactions}.
 */
public record CategorySuggestion(String category, String subcategory, BigDecimal confidence) {
}
