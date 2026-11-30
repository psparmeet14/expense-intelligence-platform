package com.xpsb.eip.categorization;

/**
 * Review state of an enrichment.
 *
 * <ul>
 *   <li>{@code AUTO_CONFIRMED} — high-confidence and taxonomy-valid; trusted without a human.</li>
 *   <li>{@code PENDING_REVIEW} — low-confidence <em>or</em> failed validation; waits for a human.</li>
 *   <li>{@code HUMAN_CONFIRMED} — a human confirmed (possibly after editing) during review.
 *       Human &gt; model, always: enrich never overwrites these, not even {@code --refresh}.</li>
 *   <li>{@code REJECTED} — a human rejected it during review; kept for audit, excluded from
 *       analytics. Never produced by the gate.</li>
 * </ul>
 */
public enum Status {
    AUTO_CONFIRMED,
    PENDING_REVIEW,
    HUMAN_CONFIRMED,
    REJECTED
}
