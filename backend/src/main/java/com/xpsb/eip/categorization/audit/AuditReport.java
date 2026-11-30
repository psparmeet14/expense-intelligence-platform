package com.xpsb.eip.categorization.audit;

import java.util.List;
import java.util.Map;

/**
 * The full result of scoring an audit run — everything the report writer needs, and
 * nothing about formatting. Pure value object produced by {@link AuditMetrics#compute}.
 *
 * <ul>
 *   <li>{@code total}/{@code correct}/{@code accuracy} — overall.</li>
 *   <li>{@code perCategory} — precision/recall/f1 per category, in {@code Categories.ALL} order.</li>
 *   <li>{@code confusion} — actual → (predicted → count); rows are actual categories,
 *       columns include {@code INVALID}. Only non-zero cells are present.</li>
 *   <li>{@code confidenceBuckets} — accuracy per confidence band.</li>
 *   <li>{@code misclassified} — every wrong prediction, for error analysis.</li>
 *   <li>{@code invalidCount} — predictions the model returned outside the 11 categories.</li>
 * </ul>
 */
public record AuditReport(
        int total,
        int correct,
        double accuracy,
        List<CategoryStat> perCategory,
        Map<String, Map<String, Integer>> confusion,
        List<ConfidenceBucket> confidenceBuckets,
        List<AuditItem> misclassified,
        int invalidCount) {

    /** Confusion count for (actual, predicted); 0 if that pairing never occurred. */
    public int confusionCount(String actual, String predicted) {
        return confusion.getOrDefault(actual, Map.of()).getOrDefault(predicted, 0);
    }
}
