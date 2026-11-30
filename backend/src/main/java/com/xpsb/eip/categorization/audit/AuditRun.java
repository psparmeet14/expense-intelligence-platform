package com.xpsb.eip.categorization.audit;

import java.util.List;

/**
 * Result of one audit pass: every graded {@link AuditItem} (needed for the CSV and the
 * misclassified list) plus the computed {@link AuditReport}.
 */
public record AuditRun(List<AuditItem> items, AuditReport report) {
}
