package com.xpsb.eip.web.dto;

import com.xpsb.eip.setaside.SetAsideService;

import java.math.BigDecimal;
import java.util.List;

/**
 * {@code /api/set-asides} (Phase 13.3): the set-asides as of today. Months are YYYY-MM.
 * {@code monthlyAmount} is null once a set-aside is closed ({@code closedFrom} = the month its
 * amounts stopped); {@code balance = saved − paid}. {@code suggestion} is null without 6 full
 * months of history.
 */
public record SetAsidesResponse(String month, String currency, List<Item> items, BigDecimal monthlyTotal,
                                Suggestion suggestion) {

    public record Item(Long id, String name, BigDecimal monthlyAmount, BigDecimal target, String since,
                       String closedFrom, BigDecimal saved, BigDecimal paid, BigDecimal balance) {}

    /** {@code monthly}: the suggested total a month, rounded up to ₹500, over {@code months} full months. */
    public record Suggestion(BigDecimal monthly, int months) {}

    public static SetAsidesResponse of(SetAsideService.Overview o) {
        return new SetAsidesResponse(o.month().toString(), "INR",
                o.items().stream().map(i -> new Item(i.id(), i.name(), i.monthlyAmount(), i.target(),
                        i.since().toString(), i.closedFrom() == null ? null : i.closedFrom().toString(),
                        i.saved(), i.paid(), i.balance())).toList(),
                o.monthlyTotal(),
                o.suggestion() == null ? null : new Suggestion(o.suggestion().monthly(), o.suggestion().months()));
    }
}
