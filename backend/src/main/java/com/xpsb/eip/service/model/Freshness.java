package com.xpsb.eip.service.model;

import java.time.LocalDate;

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
        return new Freshness(lastEntry, null, false, today);   // 13.1 scaffold — not implemented yet
    }
}
