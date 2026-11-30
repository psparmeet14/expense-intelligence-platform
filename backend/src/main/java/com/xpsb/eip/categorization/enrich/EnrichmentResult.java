package com.xpsb.eip.categorization.enrich;

import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.Status;

import java.math.BigDecimal;

/**
 * The pipeline's decision for one row: the enrichment plus its provenance and review
 * state. {@code category} is echoed unchanged (enrich never re-classifies).
 * {@code subcategory} is null when the category has none (Rent) or the proposed one
 * failed taxonomy validation (an invalid label is never persisted).
 */
public record EnrichmentResult(
        String merchant,
        String category,
        String subcategory,
        BigDecimal confidence,
        Source source,
        Status status,
        String rationale) {
}
