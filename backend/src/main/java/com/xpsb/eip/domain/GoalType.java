package com.xpsb.eip.domain;

import com.fasterxml.jackson.annotation.JsonValue;

import java.util.Set;

/**
 * How a budget is meant to be read. Held as a configured set in the service
 * for v1 (spec §3) — deliberately NOT a schema column until Flyway arrives.
 */
public enum GoalType {
    /** Expense category: staying under budget is good. */
    CAP("cap"),
    /** Investment: meeting/exceeding budget is good. */
    TARGET("target");

    /**
     * A deliberate in-code set, NOT a schema column: Investment is a target, every other
     * budgeted category a cap. The single source for every reader (summary views, the
     * Phase 10 budget settings).
     */
    private static final Set<String> TARGET_CATEGORIES = Set.of("Investment");

    private final String json;

    GoalType(String json) { this.json = json; }

    public static GoalType forCategory(String category) {
        return TARGET_CATEGORIES.contains(category) ? TARGET : CAP;
    }

    @JsonValue
    public String json() { return json; }
}
