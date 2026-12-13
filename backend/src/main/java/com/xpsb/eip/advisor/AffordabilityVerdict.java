package com.xpsb.eip.advisor;

import java.math.BigDecimal;

/**
 * "Can I afford this?" — the verdict plus every figure that produced it, so the answer is
 * auditable and the UI can show the arithmetic (not just the model's prose). Since Phase 13.3 the
 * room is flexible money left — the same figure Home shows.
 *
 * <p>Salary-derived figures are null when the band is {@link Band#PROFILE_INCOMPLETE}.
 * {@code fromSetAside} is what the chosen set-aside covers (zero without one); the room is
 * judged against the rest ({@code amount − fromSetAside}). {@code couldCover}: with no set-aside
 * chosen and too little room, one whose balance would cover the whole amount.
 */
public record AffordabilityVerdict(
        Band band,
        BigDecimal amount,
        String category,                       // nullable — the check works without one
        BigDecimal salary,
        BigDecimal commitments,
        BigDecimal setAsides,
        BigDecimal flexible,                   // salary − commitments − set-asides
        BigDecimal everydaySpent,
        BigDecimal roomBefore,                 // flexible left this month
        BigDecimal roomAfter,                  // roomBefore − (amount − fromSetAside)
        Integer daysLeft,
        BigDecimal perDayAfter,                // roomAfter ÷ daysLeft
        SetAsideRef setAside,                  // nullable: the set-aside chosen to pay from
        BigDecimal fromSetAside,
        SetAsideRef couldCover,                // nullable
        BigDecimal categoryBudget,             // nullable (unbudgeted / no category)
        BigDecimal categoryActual,             // nullable
        BigDecimal categoryRoom,               // nullable
        int similarMonths,                     // months in the last 3 with spend in this category
        BigDecimal similarTotal,               // total spent in this category over the last 3 months
        boolean affordableNextMonth,           // a fresh month's flexible money would cover it
        String note) {

    /** A set-aside and its balance today. */
    public record SetAsideRef(Long id, String name, BigDecimal balance) {}
}
