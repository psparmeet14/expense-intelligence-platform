package com.xpsb.eip.advisor;

/**
 * The affordability verdict. Computed in Java from the numbers below; the LLM may
 * narrate it but never change it.
 */
public enum Band {
    /** Fits in half of what's left to spend this month and stays under any category budget — or a set-aside covers it. */
    COMFORTABLE,
    /** Affordable, but tight — it takes more than half of what's left, or pushes its category past its budget. */
    STRETCH,
    /** More than what's left to spend this month — hold off (strict, per the locked design). */
    POSTPONE,
    /** No salary, or no monthly commitments, yet — the advisor can't judge until Plan has both. */
    PROFILE_INCOMPLETE
}
