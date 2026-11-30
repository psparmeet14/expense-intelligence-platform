package com.xpsb.eip.split;

import java.util.List;

/**
 * Port: extract the line items written in a multi-item description (Phase 5).
 * Implementations parse what the TEXT says — they are deliberately NOT given the parent
 * amount, so there is no target to balance against; the external exact-sum gate
 * ({@link SplitValidator}) is the oracle, applied after extraction.
 */
public interface ItemExtractor {

    /**
     * @param description        the raw multi-item cell, e.g. "lunch (30) + tea (30)"
     * @param parentCategory     the parent row's (immutable) category, for subcategory context
     * @param allowedSubcategories valid children of that category (may be empty)
     * @return the items as written; empty when the text doesn't state per-item amounts
     */
    List<ExtractedItem> extract(String description, String parentCategory, List<String> allowedSubcategories);
}
