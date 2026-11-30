package com.xpsb.eip.categorization.audit;

/**
 * Accuracy within one confidence band, e.g. {@code "[0.8, 1.0]"}. Tells us whether the
 * model's self-reported confidence is calibrated — high-confidence rows should be more
 * accurate than low-confidence ones. {@code accuracy} is {@code correct / count}
 * (0 when the band is empty).
 */
public record ConfidenceBucket(
        String label,
        int count,
        int correct,
        double accuracy) {
}
