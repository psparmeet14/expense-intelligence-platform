package com.xpsb.eip.service.model;

import java.time.LocalDate;

/**
 * Month-level run-rate context (spec §1.1 §4). {@code partialMonth} is true only
 * for the current calendar month; then the budget bars carry a real projection.
 * For a complete month {@code daysElapsed == daysInMonth}.
 *
 * <p>Phase 13.1 freshness, current month only: {@code asOf} is the date the month is measured
 * to — today, or the last entry when the data is behind (see {@link Freshness}) — and
 * {@code daysElapsed} counts to it (0 when the last entry is before this month).
 * {@code lastEntry}/{@code behindDays}/{@code behind} are null/false for complete months.
 */
public record ProjectionMeta(boolean partialMonth, int daysElapsed, int daysInMonth,
                             LocalDate asOf, LocalDate lastEntry, Integer behindDays, boolean behind) {

    /** A meta without a freshness signal (complete months, tests). */
    public ProjectionMeta(boolean partialMonth, int daysElapsed, int daysInMonth) {
        this(partialMonth, daysElapsed, daysInMonth, null, null, null, false);
    }
}
