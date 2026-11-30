package com.xpsb.eip.repository.projection;

/**
 * Minimal projection for the blind audit: only the id (carried through for the report,
 * never sent to the model), the description (the sole model input), and the human
 * category (held back for grading). No amount/date/merchant is loaded.
 */
public interface AuditRowProjection {
    String getTxnId();
    String getDescription();
    String getCategory();
}
