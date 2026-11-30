package com.xpsb.eip.domain;

/** Verdict for one budget line. cap → UNDER/OVER; target → MET/SHORT (spec §3). */
public enum BudgetStatus {
    UNDER, OVER, MET, SHORT
}
