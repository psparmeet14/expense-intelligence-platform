package com.xpsb.eip.categorization;

import java.util.List;

/**
 * The LLM seam for live suggestion (Phase 3): predict the most likely top-level
 * categories for a description, ranked. Distinct from {@link Categorizer} (audit, single
 * blind prediction) and {@link Enricher} (merchant/subcategory within a known category):
 * this ranks the closed set for a human who is about to choose.
 *
 * <p>Optional at runtime — only wired when a chat model is configured (the app boots
 * without one). Callers must degrade to rule-only when it is absent.
 */
public interface CategorySuggester {

    /** Up to {@code max} categories from the closed set, most likely first. */
    List<CategorySuggestion> suggest(String description, int max);
}
