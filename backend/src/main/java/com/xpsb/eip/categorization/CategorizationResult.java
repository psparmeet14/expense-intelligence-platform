package com.xpsb.eip.categorization;

import java.math.BigDecimal;

/**
 * Output of the {@link Categorizer} port. Audit reads these three fields only.
 *
 * <p>{@code category} is one of the 11 {@link Categories} or {@link Categories#INVALID}.
 * {@code confidence} is the model's self-reported score in [0,1] (a weak, coarse
 * triage signal — the real trust signal is the blind-audit accuracy). {@code rationale}
 * is a one-line explanation, useful for error analysis.
 */
public record CategorizationResult(String category, BigDecimal confidence, String rationale) {
}
