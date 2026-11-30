package com.xpsb.eip.categorization.audit;

import com.xpsb.eip.categorization.Categories;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure scoring of a blind audit — no Spring, no IO, no randomness, so it is exhaustively
 * unit-testable. Turns a list of graded {@link AuditItem}s into an {@link AuditReport}:
 * overall accuracy, per-category precision/recall/f1, a confusion matrix, accuracy by
 * confidence band, the misclassified list, and the count of out-of-set predictions.
 */
public final class AuditMetrics {

    /** Band edges: [0,0.2) [0.2,0.4) [0.4,0.6) [0.6,0.8) [0.8,1.0] (last is inclusive). */
    private static final double[] BAND_EDGES = {0.0, 0.2, 0.4, 0.6, 0.8, 1.0};

    private AuditMetrics() {
    }

    public static AuditReport compute(List<AuditItem> items) {
        int total = items.size();
        int correct = 0;
        int invalidCount = 0;

        Map<String, Integer> support = new HashMap<>();        // actual counts (recall denom)
        Map<String, Integer> predicted = new HashMap<>();      // predicted counts (precision denom)
        Map<String, Integer> truePositive = new HashMap<>();   // agreement per category
        Map<String, Map<String, Integer>> confusion = new LinkedHashMap<>();
        List<AuditItem> misclassified = new ArrayList<>();

        for (AuditItem item : items) {
            support.merge(item.actual(), 1, Integer::sum);
            predicted.merge(item.predicted(), 1, Integer::sum);
            if (Categories.INVALID.equals(item.predicted())) {
                invalidCount++;
            }
            if (item.correct()) {
                correct++;
                truePositive.merge(item.actual(), 1, Integer::sum);
            } else {
                misclassified.add(item);
            }
            confusion.computeIfAbsent(item.actual(), k -> new LinkedHashMap<>())
                    .merge(item.predicted(), 1, Integer::sum);
        }

        double accuracy = total == 0 ? 0.0 : (double) correct / total;

        List<CategoryStat> perCategory = new ArrayList<>();
        for (String category : Categories.ALL) {
            int sup = support.getOrDefault(category, 0);
            int pred = predicted.getOrDefault(category, 0);
            int tp = truePositive.getOrDefault(category, 0);
            double precision = pred == 0 ? 0.0 : (double) tp / pred;
            double recall = sup == 0 ? 0.0 : (double) tp / sup;
            double f1 = (precision + recall) == 0.0 ? 0.0 : 2 * precision * recall / (precision + recall);
            perCategory.add(new CategoryStat(category, sup, pred, tp, precision, recall, f1));
        }

        return new AuditReport(total, correct, accuracy, perCategory, confusion,
                confidenceBuckets(items), misclassified, invalidCount);
    }

    private static List<ConfidenceBucket> confidenceBuckets(List<AuditItem> items) {
        int bands = BAND_EDGES.length - 1;
        int[] count = new int[bands];
        int[] correct = new int[bands];
        int naCount = 0;
        int naCorrect = 0;

        for (AuditItem item : items) {
            BigDecimal confidence = item.confidence();
            if (confidence == null) {
                naCount++;
                if (item.correct()) {
                    naCorrect++;
                }
                continue;
            }
            int idx = bandIndex(confidence.doubleValue(), bands);
            count[idx]++;
            if (item.correct()) {
                correct[idx]++;
            }
        }

        List<ConfidenceBucket> buckets = new ArrayList<>();
        for (int i = 0; i < bands; i++) {
            String closing = (i == bands - 1) ? "]" : ")";
            String label = String.format("[%.1f, %.1f%s", BAND_EDGES[i], BAND_EDGES[i + 1], closing);
            double acc = count[i] == 0 ? 0.0 : (double) correct[i] / count[i];
            buckets.add(new ConfidenceBucket(label, count[i], correct[i], acc));
        }
        if (naCount > 0) {
            buckets.add(new ConfidenceBucket("n/a (no confidence)", naCount, naCorrect,
                    (double) naCorrect / naCount));
        }
        return buckets;
    }

    /** Map a confidence to a band index; 1.0 falls in the last (inclusive) band. */
    private static int bandIndex(double value, int bands) {
        if (value <= 0.0) {
            return 0;
        }
        if (value >= 1.0) {
            return bands - 1;
        }
        return Math.min((int) Math.floor(value / 0.2), bands - 1);
    }
}
