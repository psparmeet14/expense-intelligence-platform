package com.xpsb.eip.categorization;

/**
 * The single LLM seam (Clean Architecture port). Kept in the domain layer with no
 * Spring AI imports, so the audit service is unit-testable without the framework or
 * the network. The Spring AI adapter is the only implementation that imports ChatClient.
 */
public interface Categorizer {

    /**
     * Audit path ({@code input.knownCategory() == null}): the model predicts the
     * top-level category from the description alone, choosing exactly one of the 11
     * {@link Categories} (or {@link Categories#INVALID} if it returns anything else).
     * The enrich path (non-null knownCategory) is Task 2 — not implemented yet.
     */
    CategorizationResult categorize(CategorizationInput input);
}
