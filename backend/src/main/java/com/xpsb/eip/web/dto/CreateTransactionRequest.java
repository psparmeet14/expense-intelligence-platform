package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * POST /api/transactions body (Phase 3 entry form). {@code suggestionSource} echoes the
 * {@code source} of the accepted suggestion — {@code "RULE"} or {@code "LLM"} — or is
 * omitted/null for a manual choice (→ HUMAN). The distinction is preserved on the row so
 * the rule layer's share of accepted suggestions stays measurable. The server re-validates
 * everything; the form's checks are only UX.
 *
 * <p>{@code items} (Phase 5 fast-follow): a confirmed line-item split accepted at entry.
 * Omitted/empty for a plain row; when present the server re-runs the exact-sum gate.
 *
 * <p>{@code setAsideId} (Phase 13.3): an expense paid from that set-aside; omitted/null = from
 * the month's own money.
 *
 * <p>{@code id} (Phase 13.4): a UUID the form made up for this entry, so that sending it twice adds
 * it once. Omitted/null = the server makes one up.
 */
public record CreateTransactionRequest(
        LocalDate date,
        BigDecimal amount,
        String txnType,
        String category,
        String subcategory,
        String merchant,
        String description,
        String suggestionSource,
        List<Item> items,
        Long setAsideId,
        UUID id) {

    public record Item(String label, BigDecimal amount, String subcategory) {
    }
}
