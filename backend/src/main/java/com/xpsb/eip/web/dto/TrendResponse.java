package com.xpsb.eip.web.dto;

import java.math.BigDecimal;
import java.util.List;

/** Wire shape of GET /api/summary/trend — mirrors spec §3 exactly. */
public record TrendResponse(String from, String to, String currency, List<Point> points) {

    public record Point(String month, BigDecimal totalSpent, BigDecimal totalInvested) {
    }
}
