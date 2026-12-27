package com.xpsb.eip.web.dto;

import com.xpsb.eip.web.dto.CreateTransactionRequest.Item;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * PUT /api/transactions/{id} body (Phase 13.4): the whole entry as the form has it, plus the
 * {@code version} it read. {@code items}: null keeps the split while the amount, category and
 * description are unchanged; empty removes it; two or more replace it.
 */
public record ChangeTransactionRequest(
        Long version,
        LocalDate date,
        BigDecimal amount,
        String txnType,
        String category,
        String subcategory,
        String merchant,
        String description,
        String suggestionSource,
        List<Item> items,
        Long setAsideId) {
}
