package com.xpsb.eip.categorization.audit;

/**
 * One labelled expense row fed into the audit: the model sees only {@code description}
 * (blind); {@code category} is the human label held back for grading. {@code txnId} is
 * carried through for the misclassified list and CSV, never sent to the model.
 */
public record AuditRow(String txnId, String description, String category) {
}
