package com.xpsb.eip.service.model;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;

/**
 * Cross-category total (Phase 4.1 sum_categories). {@code breakdown} carries each requested
 * category's expense total; {@code grandTotal} is their sum — both computed in SummaryService,
 * so the NL layer (and the client) only relay numbers, never add them. Expense flow only;
 * Investment is rejected upstream (not summable with consumption).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record CategoryTotals(Scope scope, String txnType, List<Line> breakdown, BigDecimal grandTotal) {

    /** Exactly one form is populated: either {@code month}, or {@code from}+{@code to}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Scope(String month, String from, String to) {
    }

    public record Line(String category, BigDecimal total) {
    }
}
