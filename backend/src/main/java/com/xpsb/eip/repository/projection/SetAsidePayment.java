package com.xpsb.eip.repository.projection;

import java.math.BigDecimal;
import java.time.LocalDate;

/** An expense marked as paid from a set-aside (Phase 13.3) — one row of the balance replay. */
public interface SetAsidePayment {
    String getTxnId();
    Long getSetAsideId();
    LocalDate getTxnDate();
    String getCategory();
    BigDecimal getAmount();
}
