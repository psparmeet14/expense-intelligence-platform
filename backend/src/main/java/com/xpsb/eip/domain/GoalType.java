package com.xpsb.eip.domain;

import com.fasterxml.jackson.annotation.JsonValue;

/**
 * How a budget is meant to be read. Held as a configured set in the service
 * for v1 (spec §3) — deliberately NOT a schema column until Flyway arrives.
 */
public enum GoalType {
    /** Expense category: staying under budget is good. */
    CAP("cap"),
    /** Investment: meeting/exceeding budget is good. */
    TARGET("target");

    private final String json;

    GoalType(String json) { this.json = json; }

    @JsonValue
    public String json() { return json; }
}
