package com.xpsb.eip.categorization;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class ConfidenceGateTest {

    private final ConfidenceGate gate = new ConfidenceGate(new BigDecimal("0.80"));

    @Test
    void atThreshold_isAutoConfirmed() {
        assertThat(gate.evaluate(new BigDecimal("0.80"), true)).isEqualTo(Status.AUTO_CONFIRMED);
    }

    @Test
    void justBelowThreshold_isPendingReview() {
        assertThat(gate.evaluate(new BigDecimal("0.79"), true)).isEqualTo(Status.PENDING_REVIEW);
    }

    @Test
    void wellAboveThreshold_isAutoConfirmed() {
        assertThat(gate.evaluate(new BigDecimal("1.00"), true)).isEqualTo(Status.AUTO_CONFIRMED);
    }

    @Test
    void zeroConfidence_isPendingReview() {
        assertThat(gate.evaluate(BigDecimal.ZERO, true)).isEqualTo(Status.PENDING_REVIEW);
    }

    @Test
    void invalidTaxonomy_isAlwaysPendingReview_evenAtFullConfidence() {
        // §5.4: an out-of-set subcategory / empty merchant needs a human no matter the score
        assertThat(gate.evaluate(new BigDecimal("1.00"), false)).isEqualTo(Status.PENDING_REVIEW);
    }

    @Test
    void nullConfidence_isPendingReview() {
        assertThat(gate.evaluate(null, true)).isEqualTo(Status.PENDING_REVIEW);
    }

    @Test
    void gateNeverAutoConfirmsInvalid_norEverReturnsRejected() {
        // sweep a range; REJECTED is a human action, never produced by the gate
        for (int pct = 0; pct <= 100; pct += 5) {
            BigDecimal c = new BigDecimal(pct).movePointLeft(2);
            assertThat(gate.evaluate(c, false)).isEqualTo(Status.PENDING_REVIEW);
            assertThat(gate.evaluate(c, true)).isIn(Status.AUTO_CONFIRMED, Status.PENDING_REVIEW);
        }
    }
}
