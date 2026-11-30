package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Row-level detail projection for the drill-down. Selects ONLY the columns the
 * DTO exposes — internal/audit columns (raw_ref, source, confidence, created_at, …)
 * are never even loaded, let alone serialized.
 * {@code categorizationStatus} joined the allow-list in Phase 2.5 so the client can
 * bucket untrusted subcategory labels exactly like the by-subcategory endpoint does.
 * {@code txnId}/{@code splitStatus} joined in Phase 5 for SERVER-SIDE use only — the
 * service uses them to nest confirmed line items under split parents; the id is still
 * never serialized (the response DTO simply has no field for it).
 */
public interface TransactionDetailProjection {
    LocalDate getTxnDate();
    BigDecimal getAmount();
    String getTxnType();
    String getSubcategory();
    String getMerchant();
    String getDescription();
    String getCategorizationStatus();
    String getTxnId();
    String getSplitStatus();
}
