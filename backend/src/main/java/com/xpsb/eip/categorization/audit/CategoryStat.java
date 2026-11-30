package com.xpsb.eip.categorization.audit;

/**
 * Per-category scores for one of the 11 categories.
 *
 * <ul>
 *   <li>{@code support} — how many rows the human labelled this category (denominator of recall).</li>
 *   <li>{@code predicted} — how many rows the model predicted this category (denominator of precision).</li>
 *   <li>{@code truePositives} — rows where both agree.</li>
 *   <li>{@code precision} — tp / predicted (0 when the model never predicted this category).</li>
 *   <li>{@code recall} — tp / support (0 when no rows have this category).</li>
 *   <li>{@code f1} — harmonic mean of precision and recall (0 when both are 0).</li>
 * </ul>
 * Rates are exact ratios in [0,1]; the report writer formats them.
 */
public record CategoryStat(
        String category,
        int support,
        int predicted,
        int truePositives,
        double precision,
        double recall,
        double f1) {
}
