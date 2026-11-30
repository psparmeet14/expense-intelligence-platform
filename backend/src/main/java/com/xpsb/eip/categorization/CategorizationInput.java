package com.xpsb.eip.categorization;

import java.util.List;

/**
 * Input to the {@link Categorizer} port.
 *
 * <p>Two shapes, one record:
 * <ul>
 *   <li><b>audit</b> ({@link #forAudit}) — {@code knownCategory == null}: the model predicts
 *       the top-level category blind; {@code allowedSubcategories} is empty.</li>
 *   <li><b>enrich</b> ({@link #forEnrich}) — {@code knownCategory} set: the model extracts a
 *       merchant and a subcategory <em>within</em> that trusted category, choosing only from
 *       {@code allowedSubcategories} (the closed set valid for that category).</li>
 * </ul>
 */
public record CategorizationInput(String description, String knownCategory, List<String> allowedSubcategories) {

    public CategorizationInput {
        allowedSubcategories = allowedSubcategories == null ? List.of() : List.copyOf(allowedSubcategories);
    }

    /** Blind audit: category hidden, no subcategory set. */
    public static CategorizationInput forAudit(String description) {
        return new CategorizationInput(description, null, List.of());
    }

    /** Enrich within a trusted category, constrained to its valid subcategories. */
    public static CategorizationInput forEnrich(String description, String knownCategory,
                                                List<String> allowedSubcategories) {
        return new CategorizationInput(description, knownCategory, allowedSubcategories);
    }
}
