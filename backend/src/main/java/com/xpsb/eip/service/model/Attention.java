package com.xpsb.eip.service.model;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.GoalType;

/**
 * What a budget line needs you to know (Phase 14), the most pressing first: the order the budget list
 * comes in. Decided here only, so the bars, the alerts and the check-in always agree.
 */
public enum Attention {
    /** A limit already passed. */
    OVER,
    /** An investment missed. Only once the month has ended: until then it just isn't made yet. */
    SHORT,
    /** Within its limit so far, but not at this pace. */
    HEADING_OVER,
    NONE;

    public static Attention of(BudgetVsActualItem item, boolean monthRunning) {
        if (item.goalType() == GoalType.TARGET) {
            return !monthRunning && item.status() == BudgetStatus.SHORT ? SHORT : NONE;
        }
        if (item.status() == BudgetStatus.OVER) {
            return OVER;
        }
        return item.projectedStatus() == BudgetStatus.OVER ? HEADING_OVER : NONE;
    }
}
