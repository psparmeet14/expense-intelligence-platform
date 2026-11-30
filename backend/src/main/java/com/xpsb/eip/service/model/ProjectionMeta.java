package com.xpsb.eip.service.model;

/**
 * Month-level run-rate context (spec §1.1 §4). {@code partialMonth} is true only
 * for the current calendar month; then the budget bars carry a real projection.
 * For a complete month {@code daysElapsed == daysInMonth}.
 */
public record ProjectionMeta(boolean partialMonth, int daysElapsed, int daysInMonth) {
}
