package com.xpsb.eip.service.model;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * How current the recorded data is (Phase 13.1). {@code lastEntry} is the latest entry dated
 * today or earlier — null when nothing is recorded. Data is <em>behind</em> when that is
 * {@value #BEHIND_AFTER_DAYS} or more days ago (entries up to yesterday count as current: a
 * day with no spending is normal); then the current month's figures are worked out as of the
 * last entry ({@code asOf}) instead of today, and the UI says so.
 */
public record Freshness(LocalDate lastEntry, Integer behindDays, boolean behind, LocalDate asOf) {

    public static final int BEHIND_AFTER_DAYS = 2;

    public static Freshness of(LocalDate today, LocalDate lastEntry) {
        if (lastEntry == null) {
            return new Freshness(null, null, false, today);
        }
        int days = (int) ChronoUnit.DAYS.between(lastEntry, today);
        boolean behind = days >= BEHIND_AFTER_DAYS;
        return new Freshness(lastEntry, days, behind, behind ? lastEntry : today);
    }
}
