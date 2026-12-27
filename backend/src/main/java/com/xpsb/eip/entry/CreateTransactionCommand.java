package com.xpsb.eip.entry;

import com.xpsb.eip.split.ExtractedItem;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * A new transaction from the in-app entry form (Phase 3). {@code suggestionSource} records
 * the ORIGIN of an accepted suggestion — {@code RULE} (deterministic merchant_map hit, free)
 * or {@code LLM} (model call) — or {@code null} for a manual choice (→ HUMAN). This is kept
 * distinct from confirmation: every app row is HUMAN_CONFIRMED (the human chose), and
 * {@code categorization_source} preserves who suggested it, so "rules vs model share of
 * accepted suggestions" stays answerable.
 *
 * <p>{@code items} (Phase 5 fast-follow): a confirmed line-item split, present when the user
 * accepted the entry-time proposal. Server re-validates the exact-sum gate before persisting;
 * null/empty = a plain unsplit row.
 *
 * <p>{@code id} (Phase 13.4): the id the form gave the entry, so sending it twice adds it once.
 * Null = the server picks one.
 */
public record CreateTransactionCommand(
        LocalDate date,
        BigDecimal amount,
        String txnType,
        String category,
        String subcategory,
        String merchant,
        String description,
        String suggestionSource,
        List<ExtractedItem> items,
        Long setAsideId,
        UUID id) {

    /** Without an id of its own. */
    public CreateTransactionCommand(LocalDate date, BigDecimal amount, String txnType, String category,
                                    String subcategory, String merchant, String description,
                                    String suggestionSource, List<ExtractedItem> items, Long setAsideId) {
        this(date, amount, txnType, category, subcategory, merchant, description, suggestionSource, items, setAsideId, null);
    }
}
