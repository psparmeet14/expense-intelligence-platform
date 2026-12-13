package com.xpsb.eip.service;

import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The "typical month" — one definition for the whole app (Phase 12, shared from 13.1): each
 * category's MEDIAN over the last {@value #WINDOW} complete months that have any data, where a
 * month without spend in that category counts 0. Medians shrug off one-offs: one big purchase
 * doesn't make every month look expensive. The salary card sums them (outside Rent/Home); the
 * Budgets page shows them per category.
 */
public final class TypicalSpend {

    public static final int WINDOW = 6;

    private TypicalSpend() {
    }

    /**
     * Per-category medians of {@code txnType} flow over the complete months before
     * {@code month}. A category appears only if it had spend in at least one of those months.
     * Null when none of those months has data — there is no history to go on.
     */
    public static Map<String, BigDecimal> medians(TransactionRepository transactions, String txnType, YearMonth month) {
        YearMonth from = month.minusMonths(WINDOW);
        YearMonth to = month.minusMonths(1);
        Set<String> dataMonths = new HashSet<>();
        for (String m : transactions.months()) {
            YearMonth ym = YearMonth.parse(m);
            if (!ym.isBefore(from) && !ym.isAfter(to)) {
                dataMonths.add(m);
            }
        }
        if (dataMonths.isEmpty()) {
            return null;
        }
        Map<String, Map<String, BigDecimal>> byCategory = new HashMap<>();
        for (CategoryMonthTotal row : transactions.categoryMonthTotals(txnType, from.toString(), to.toString())) {
            byCategory.computeIfAbsent(row.getCategory(), c -> new HashMap<>()).merge(row.getYm(), row.getTotal(), BigDecimal::add);
        }
        Map<String, BigDecimal> out = new TreeMap<>();
        byCategory.forEach((category, perMonth) -> {
            List<BigDecimal> values = dataMonths.stream()
                    .map(m -> perMonth.getOrDefault(m, BigDecimal.ZERO)).sorted().toList();
            out.put(category, median(values).setScale(2, RoundingMode.HALF_UP));
        });
        return out;
    }

    /** Median of an ascending list (mean of the middle two for an even count). */
    public static BigDecimal median(List<BigDecimal> sorted) {
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2)
                : sorted.get(n / 2 - 1).add(sorted.get(n / 2)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
    }
}
