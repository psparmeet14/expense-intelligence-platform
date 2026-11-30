package com.xpsb.eip.categorization;

import java.math.BigDecimal;

/**
 * Raw enrich extraction from the model: a normalized {@code merchant} and a
 * {@code subcategory} chosen from the category's allowed set, plus a self-reported
 * {@code confidence} and a one-line {@code rationale}. The category is <em>not</em> here —
 * enrich never touches the row's trusted top-level category. Gating and taxonomy
 * validation happen in the service, not here.
 */
public record MerchantSubcategory(String merchant, String subcategory, BigDecimal confidence, String rationale) {
}
