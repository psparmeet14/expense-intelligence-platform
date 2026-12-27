package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;

/** The fields the split batch needs per row — never the whole entity. */
public interface SplitRowProjection {
    String getTxnId();      // txn_id::text (house pattern for native uuid projections)
    long getVersion();      // as read, so a verdict on it can't land on a row changed since
    String getDescription();
    BigDecimal getAmount();
    String getCategory();
}
