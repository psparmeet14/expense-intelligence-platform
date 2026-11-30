package com.xpsb.eip.split;

/**
 * Parent-row split state ({@code transactions.split_status}, V4). Items themselves reuse the
 * categorization {@link com.xpsb.eip.categorization.Status} vocabulary; this enum is the
 * parent's summary of them, plus the two states items never have:
 *
 * <ul>
 *   <li>{@code NOT_SPLITTABLE} — machine verdict: single-item shape (pre-filter) or the
 *       extractor found nothing usable. Free to re-examine on {@code --refresh}.</li>
 *   <li>{@code AUTO_CONFIRMED} — extraction passed the exact-sum gate + taxonomy check.</li>
 *   <li>{@code PENDING_REVIEW} — a proposal exists but failed a gate; a human decides.</li>
 *   <li>{@code HUMAN_CONFIRMED} — a human confirmed (possibly edited) the items. Sticky.</li>
 *   <li>{@code REJECTED} — a human said "don't split this". Sticky, same rule as
 *       HUMAN_CONFIRMED: the machine never revisits a human decision, even on --refresh.</li>
 * </ul>
 *
 * (NULL in the column = not yet examined; no enum constant on purpose.)
 */
public enum SplitStatus {
    NOT_SPLITTABLE,
    AUTO_CONFIRMED,
    PENDING_REVIEW,
    HUMAN_CONFIRMED,
    REJECTED
}
