package com.xpsb.eip.service.model;

import java.math.BigDecimal;
import java.util.List;

/**
 * Category-averages view (Phase 3.2): per-category monthly mean AND median over two windows
 * of COMPLETE months — the in-progress month is excluded and named ({@code excludedPartialMonth}),
 * since a partial month drags every mean down. {@code avg12} (trailing 12 complete months) is the
 * headline; {@code avgAll} is the drift baseline. Investment is separated from the spend categories
 * — it's a target to raise, not a cost to cut, and mixing it into "expenses" inverts its meaning.
 */
public record CategoryAverages(
        Window window12,
        Window windowAll,
        String excludedPartialMonth,   // null if the latest month is already complete
        List<Item> categories,
        Item investment) {

    /** The inclusive month range a window covered, and how many calendar months that is. */
    public record Window(String from, String to, int months) {
    }

    public record Item(
            String category,
            BigDecimal avg12,
            BigDecimal median12,
            BigDecimal avgAll,
            BigDecimal medianAll,
            BigDecimal budget,               // null for unbudgeted categories
            BigDecimal avg12VsBudgetPct,     // (avg12 − budget)/budget × 100; null when no budget
            int activeMonths12) {            // months in the trailing-12 window with any spend
    }
}
