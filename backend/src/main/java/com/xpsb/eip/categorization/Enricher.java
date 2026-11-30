package com.xpsb.eip.categorization;

/**
 * The enrich half of the LLM seam (kept separate from {@link Categorizer} because the
 * two modes return different structured shapes). Given a description and the row's
 * <em>known</em> category plus that category's allowed subcategories, extract a merchant
 * and a subcategory. Domain-side and framework-free; {@code SpringAiCategorizer} is the
 * only adapter, and it implements both seams.
 */
public interface Enricher {

    /**
     * Extract merchant + subcategory for a row whose category is already trusted.
     * Requires {@code input.knownCategory() != null}. Returns the raw model extraction;
     * confidence gating and taxonomy validation are the service's job.
     */
    MerchantSubcategory enrich(CategorizationInput input);
}
