package com.xpsb.eip.split;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/**
 * The Phase 5 correctness oracle — deterministic, not model confidence (the audit proved
 * confidence is uncalibrated; it is metadata here, never a gate):
 *
 * <ol>
 *   <li><b>Exact-sum gate:</b> SUM(items.amount) must equal the parent amount exactly
 *       (BigDecimal compareTo, no epsilon). Off by a paisa → not confirmed.</li>
 *   <li><b>Shape:</b> at least two items (a one-item "split" is not a split), every label
 *       non-blank, every amount positive.</li>
 *   <li><b>Taxonomy:</b> an item's subcategory, when present, must be a valid child of the
 *       PARENT's category — same closed-set rule as enrich.</li>
 * </ol>
 */
public final class SplitValidator {

    public enum Verdict {
        /** All gates passed — safe to auto-confirm. */
        VALID,
        /** Nothing usable extracted (empty, or a single item) — not splittable by machine. */
        NOT_SPLITTABLE,
        /** A real proposal that failed a gate (sum mismatch, bad amount/label/subcategory) — human decides. */
        NEEDS_REVIEW
    }

    private SplitValidator() {
    }

    public static Verdict validate(List<ExtractedItem> items, BigDecimal parentAmount,
                                   Set<String> allowedSubcategories) {
        if (items == null || items.size() < 2) {
            return Verdict.NOT_SPLITTABLE;
        }
        BigDecimal sum = BigDecimal.ZERO;
        for (ExtractedItem item : items) {
            if (item.label() == null || item.label().isBlank()
                    || item.amount() == null || item.amount().signum() <= 0) {
                return Verdict.NEEDS_REVIEW;
            }
            if (item.subcategory() != null && !allowedSubcategories.contains(item.subcategory())) {
                return Verdict.NEEDS_REVIEW;
            }
            sum = sum.add(item.amount());
        }
        // The oracle: exact equality, scale-insensitive (30 == 30.00), no tolerance.
        return sum.compareTo(parentAmount) == 0 ? Verdict.VALID : Verdict.NEEDS_REVIEW;
    }
}
