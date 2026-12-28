package com.xpsb.eip.web.dto;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.service.model.Attention;
import com.xpsb.eip.service.model.Commitments;

import java.math.BigDecimal;
import java.util.List;

/**
 * Wire shape of GET /api/summary/budget-vs-actual (spec §3 + §1.1 run-rate).
 *
 * The envelope's {@code partialMonth}/{@code daysElapsed}/{@code daysInMonth} and
 * each item's {@code projected*} fields carry the committed-aware month-end
 * projection. For a complete month {@code partialMonth=false} and the projection
 * equals the actual. {@code actual}/{@code status}/{@code delta}/{@code pctUsed}
 * are always actual-to-date; the UI shows both.
 *
 * Phase 13.1 freshness (current month only, else null/false): {@code lastEntry} is the latest
 * entry dated today or earlier (YYYY-MM-DD); when {@code behind} (2+ days ago) the to-date
 * figures and {@code daysElapsed} are measured to that entry, not today.
 *
 * Phase 13.3: an item's {@code commitment} marks the five fixed categories, whose budget is a
 * monthly commitment rather than a limit. {@code fromSetAsides}: what set-asides paid in that
 * category, left out of {@code actual}.
 *
 * Phase 14: an item's {@code attention} is OVER, SHORT, HEADING_OVER or null, and the items come in that
 * order. {@code commitments}: what they come to and how much is paid; null without any.
 */
public record BudgetVsActualResponse(
        String month,
        String currency,
        boolean partialMonth,
        int daysElapsed,
        int daysInMonth,
        String lastEntry,
        Integer behindDays,
        boolean behind,
        Commitments commitments,
        List<Item> items) {

    public record Item(
            String category,
            BigDecimal budget,
            BigDecimal actual,
            BigDecimal delta,
            BigDecimal pctUsed,
            GoalType goalType,
            BudgetStatus status,
            BigDecimal projectedActual,
            BigDecimal projectedPctUsed,
            BudgetStatus projectedStatus,
            boolean commitment,
            BigDecimal fromSetAsides,
            Attention attention) {
    }
}
