package com.xpsb.eip.categorization;

import java.util.Optional;

/**
 * Port over the {@code merchant_map} rule layer — the cheap, deterministic, zero-token
 * first pass. A hit short-circuits the LLM. The table grows only through the
 * human-gated seed file (spec §7), never from unreviewed model output.
 */
public interface MerchantMapLookup {

    /**
     * A matching rule for this description <em>within the row's category</em>, if any.
     * Category-scoped so a token rule (e.g. {@code %milk%} → Groceries/Meat-Dairy) can't
     * misfire on a same-token row in another category (an Eat Out "milk").
     */
    Optional<MerchantMapHit> lookup(String description, String category);

    /**
     * A matching rule for this description across ALL categories — the rule proposes the
     * category (Phase 3 live-suggest, where the category isn't chosen yet). Most-specific
     * (longest) pattern wins.
     */
    Optional<MerchantMapHit> lookupAnyCategory(String description);

    /**
     * One merchant_map row. {@code merchant} is the canonical name — {@code null} for a
     * wildcard pattern (a match rule, not a merchant identity). {@code category}/
     * {@code subcategory} are the rule's mapping.
     */
    record MerchantMapHit(String merchant, String category, String subcategory) {
    }
}
