package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One review-queue row. Unlike the drill-down projection this DOES expose the id and
 * version — the review write path needs them to address the row and prove freshness
 * (optimistic lock). A deliberate, separate surface from the read-only drill-down,
 * whose allow-list keeps ids hidden.
 */
public interface ReviewQueueProjection {
    String getTxnId();
    Long getVersion();
    LocalDate getTxnDate();
    BigDecimal getAmount();
    String getDescription();
    String getCategory();
    String getMerchant();
    String getSubcategory();
    BigDecimal getConfidence();
}
