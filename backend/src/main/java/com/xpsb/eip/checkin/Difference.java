package com.xpsb.eip.checkin;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * A category's spending next to its usual: {@code amount = spent − usual}, so more than usual is
 * positive. Cards name one only when it {@link #standsOut()}: a small one says nothing.
 */
public record Difference(String category, BigDecimal spent, BigDecimal usual, BigDecimal amount) {

    /** A line has to be about at least this much, and at least a quarter of the usual (approved plan). */
    static final BigDecimal LEAST = BigDecimal.valueOf(500);
    static final BigDecimal LEAST_SHARE = new BigDecimal("0.25");

    static Difference of(String category, BigDecimal spent, BigDecimal usual) {
        return new Difference(category, spent.setScale(2, RoundingMode.HALF_UP), usual.setScale(2, RoundingMode.HALF_UP),
                spent.subtract(usual).setScale(2, RoundingMode.HALF_UP));
    }

    boolean standsOut() {
        BigDecimal size = amount.abs();
        return size.compareTo(LEAST) >= 0 && size.compareTo(usual.multiply(LEAST_SHARE)) >= 0;
    }
}
