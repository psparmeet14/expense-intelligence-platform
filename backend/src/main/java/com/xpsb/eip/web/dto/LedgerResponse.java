package com.xpsb.eip.web.dto;

import com.xpsb.eip.ledger.LedgerService;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code GET /api/ledger} (Phase 11). {@code count}/{@code totalSpent}/{@code totalInvested}
 * cover every line matching the filters; {@code dayTotals} (spent, keyed YYYY-MM-DD) the days on
 * this page, whole-day even when the page ends mid-day. {@code entry} is the original text of
 * the entry a split item came from (null for unsplit lines).
 */
public record LedgerResponse(int page, int size, boolean hasMore, long count, BigDecimal totalSpent,
                             BigDecimal totalInvested, Map<String, BigDecimal> dayTotals,
                             List<LedgerService.Line> lines) {

    public static LedgerResponse of(LedgerService.Page p) {
        Map<String, BigDecimal> days = new LinkedHashMap<>();
        p.dayTotals().forEach((date, spent) -> days.put(date.toString(), spent));
        return new LedgerResponse(p.page(), p.size(), p.hasMore(), p.count(), p.totalSpent(),
                p.totalInvested(), days, p.lines());
    }
}
