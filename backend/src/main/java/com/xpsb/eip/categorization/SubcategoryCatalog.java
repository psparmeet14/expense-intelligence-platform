package com.xpsb.eip.categorization;

import java.util.Set;

/**
 * Port over the closed subcategory taxonomy (the {@code category_subcategory} seed).
 * The service uses it to constrain and validate enrichment: a subcategory is only ever
 * accepted if it is valid <em>for that row's already-trusted category</em>, so
 * cross-category assignment is structurally impossible.
 */
public interface SubcategoryCatalog {

    /** Valid subcategories for a category; empty if the category has none (e.g. Rent). */
    Set<String> allowedFor(String category);

    /** True iff {@code subcategory} is a valid child of {@code category}. */
    default boolean isValid(String category, String subcategory) {
        return subcategory != null && allowedFor(category).contains(subcategory);
    }
}
