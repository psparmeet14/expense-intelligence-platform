package com.xpsb.eip.review;

/**
 * One review decision as received from the client. {@code version} is the optimistic-lock
 * version the client read (stale → 409). {@code category} is accepted ONLY so the service
 * can reject any attempt to change it (400) — the review flow never mutates the trusted
 * category. {@code merchant}/{@code subcategory} are the (possibly edited) values to
 * persist on CONFIRM; ignored on REJECT.
 */
public record ReviewCommand(
        ReviewAction action,
        Long version,
        String merchant,
        String subcategory,
        String category) {
}
