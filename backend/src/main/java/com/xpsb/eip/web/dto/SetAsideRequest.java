package com.xpsb.eip.web.dto;

import java.math.BigDecimal;

/** {@code POST /api/set-asides} and {@code PUT /api/set-asides/{id}}; {@code target} null = none. */
public record SetAsideRequest(String name, BigDecimal monthlyAmount, BigDecimal target) {}
