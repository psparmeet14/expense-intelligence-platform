package com.xpsb.eip.entry;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.split.ExtractedItem;
import com.xpsb.eip.split.SplitValidator;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * What makes an entry valid, for adding ({@link TransactionCreateService}) and changing
 * ({@link EntryChangeService}) alike, so the two can't drift apart. The form's checks are only UX.
 * Paying from a set-aside is checked by its own service: adding and changing differ there.
 */
final class EntryRules {

    private static final Set<String> VALID_TXN_TYPES = Set.of("expense", "income", "investment", "transfer");

    /** What {@code transactions.amount}, a DECIMAL(12,2), can hold. */
    private static final BigDecimal MOST = new BigDecimal("9999999999.99");

    private final SubcategoryCatalog catalog;
    private final Clock clock;

    EntryRules(SubcategoryCatalog catalog, Clock clock) {
        this.catalog = catalog;
        this.clock = clock;
    }

    /** The entry's values, trimmed and checked. {@code items} is empty for a plain entry. */
    record Checked(LocalDate date, BigDecimal amount, String txnType, String category, String subcategory,
                   String merchant, String description, String source, List<ExtractedItem> items) {
        boolean split() {
            return !items.isEmpty();
        }
    }

    /** 422 on anything invalid. */
    Checked check(CreateTransactionCommand cmd) {
        if (cmd.amount() == null || cmd.amount().signum() <= 0) {
            throw new UnprocessableException("amount must be greater than 0");
        }
        if (cmd.amount().compareTo(MOST) > 0) {
            throw new UnprocessableException("amount is too large");
        }
        if (cmd.date() == null || cmd.date().isAfter(LocalDate.now(clock))) {
            throw new UnprocessableException("date must not be in the future");
        }
        String txnType = blankToNull(cmd.txnType());
        if (txnType == null || !VALID_TXN_TYPES.contains(txnType)) {
            throw new UnprocessableException("txnType must be one of " + VALID_TXN_TYPES);
        }
        if (!Categories.isValid(cmd.category())) {
            throw new UnprocessableException("category must be one of the " + Categories.ALL.size() + " categories");
        }
        Set<String> allowed = catalog.allowedFor(cmd.category());
        String subcategory = subcategory(cmd.category(), cmd.subcategory(), allowed);

        // Confirmed line items (Phase 5 fast-follow), if the user accepted the entry-time
        // split. The exact-sum gate is re-checked HERE — the form's balance chip is only UX.
        List<ExtractedItem> items = sanitizeItems(cmd.items());
        if (!items.isEmpty() && SplitValidator.validate(items, cmd.amount(), allowed) != SplitValidator.Verdict.VALID) {
            throw new UnprocessableException(
                    "split items must be at least 2, sum to the amount exactly, and use valid subcategories");
        }
        return new Checked(cmd.date(), cmd.amount(), settledType(txnType, cmd.category()), cmd.category(), subcategory,
                blankToNull(cmd.merchant()), blankToNull(cmd.description()), resolveSource(cmd.suggestionSource()), items);
    }

    /**
     * Money out is an investment exactly when its category is Investment, whichever of the two the form
     * sent: every "invested" figure counts the type, but what a person picks is the category. Income and
     * transfers stay as chosen.
     */
    static String settledType(String txnType, String category) {
        if (!"expense".equals(txnType) && !"investment".equals(txnType)) {
            return txnType;
        }
        return Categories.INVESTMENT.equals(category) ? "investment" : "expense";
    }

    /** A subcategory of {@code category}, or null for none (422 when it isn't one of its own). */
    String subcategory(String category, String raw) {
        return subcategory(category, raw, catalog.allowedFor(category));
    }

    private static String subcategory(String category, String raw, Set<String> allowed) {
        String subcategory = blankToNull(raw);
        if (allowed.isEmpty()) {
            if (subcategory != null) {
                throw new UnprocessableException("category '" + category + "' has no subcategories");
            }
        } else if (subcategory != null && !allowed.contains(subcategory)) {
            throw new UnprocessableException(
                    "subcategory '" + subcategory + "' is not valid for category '" + category + "'");
        }
        return subcategory;
    }

    /** Trim labels, blank→null subcategories; drop wholly-empty item rows the form may send. */
    static List<ExtractedItem> sanitizeItems(List<ExtractedItem> items) {
        if (items == null) {
            return List.of();
        }
        return items.stream()
                .map(e -> new ExtractedItem(e.label() == null ? null : e.label().trim(),
                        e.amount(), blankToNull(e.subcategory())))
                .filter(e -> !(e.label() == null && e.amount() == null))
                .toList();
    }

    /**
     * Two orthogonal facts: the row is HUMAN_CONFIRMED (a person chose it), and the origin is
     * preserved in {@code categorization_source} — RULE (free, deterministic) vs LLM (a paid model
     * call) vs HUMAN (typed by hand). Collapsing RULE→LLM would lose the rule layer's hit rate.
     * Any other value is a contract violation (HUMAN is not a suggester; a manual choice omits it).
     */
    private static String resolveSource(String suggestionSource) {
        String s = blankToNull(suggestionSource);
        if (s == null) {
            return Source.HUMAN.name();
        }
        if (Source.RULE.name().equalsIgnoreCase(s)) {
            return Source.RULE.name();
        }
        if (Source.LLM.name().equalsIgnoreCase(s)) {
            return Source.LLM.name();
        }
        throw new UnprocessableException(
                "suggestionSource must be RULE or LLM when present (omit it for a manual choice)");
    }

    static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
