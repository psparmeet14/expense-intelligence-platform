package com.xpsb.eip.categorization.audit;

import java.math.BigDecimal;

/**
 * One graded prediction: the human's category ({@code actual}) versus what the model
 * predicted blind ({@code predicted}) for a single expense row. Pure data — the audit
 * service pairs each transaction with the model's result to produce these, and
 * {@link AuditMetrics} scores a list of them.
 *
 * <p>{@code actual} is always one of the 11 categories (audit runs over labelled
 * expense rows). {@code predicted} is one of the 11 or
 * {@link com.xpsb.eip.categorization.Categories#INVALID}.
 */
public record AuditItem(
        String txnId,
        String description,
        String actual,
        String predicted,
        BigDecimal confidence) {

    public boolean correct() {
        return actual != null && actual.equals(predicted);
    }
}
