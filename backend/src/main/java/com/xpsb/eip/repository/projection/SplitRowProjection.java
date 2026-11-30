package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;

/** The four fields the split batch needs per row — never the whole entity. */
public interface SplitRowProjection {
    String getTxnId();      // txn_id::text (house pattern for native uuid projections)
    String getDescription();
    BigDecimal getAmount();
    String getCategory();
}
