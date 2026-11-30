package com.xpsb.eip.categorization;

import java.math.BigDecimal;

/**
 * Pure domain policy: turn a (confidence, taxonomy-valid) pair into a review
 * {@link Status}. No Spring, no IO — exhaustively unit-testable. The HIGH threshold is
 * injected (tuned from the blind-audit accuracy, not guessed).
 *
 * <p>Rules (spec §5.3–5.4):
 * <ul>
 *   <li>taxonomy-invalid output (empty merchant / out-of-set subcategory), or a missing
 *       score → {@code PENDING_REVIEW}, regardless of the model's self-reported confidence;</li>
 *   <li>otherwise {@code confidence ≥ HIGH} → {@code AUTO_CONFIRMED}, else {@code PENDING_REVIEW}.</li>
 * </ul>
 * {@code REJECTED} is a human review action, never produced here.
 */
public final class ConfidenceGate {

    private final BigDecimal highThreshold;

    public ConfidenceGate(BigDecimal highThreshold) {
        this.highThreshold = highThreshold;
    }

    public Status evaluate(BigDecimal confidence, boolean taxonomyValid) {
        if (!taxonomyValid || confidence == null) {
            return Status.PENDING_REVIEW;
        }
        return confidence.compareTo(highThreshold) >= 0 ? Status.AUTO_CONFIRMED : Status.PENDING_REVIEW;
    }
}
