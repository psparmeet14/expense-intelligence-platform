package com.xpsb.eip.advisor;

/**
 * The affordability verdict. Computed in Java from the numbers below; the LLM may
 * narrate it but never change it.
 */
public enum Band {
    /** Fits the month's discretionary room and stays under any category budget. */
    COMFORTABLE,
    /** Affordable, but tight — breaches the category cap or eats most of the room. */
    STRETCH,
    /** Would dip into the savings target — hold off (strict, per the locked design). */
    POSTPONE,
    /** No income on file yet — the advisor can't judge until the profile has one. */
    PROFILE_INCOMPLETE
}
