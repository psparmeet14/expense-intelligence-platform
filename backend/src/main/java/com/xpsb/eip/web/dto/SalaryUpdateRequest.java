package com.xpsb.eip.web.dto;

import java.math.BigDecimal;

/**
 * Body of {@code PUT /api/salary} (Phase 12). Applies from the current month onward;
 * {@code allMonths: true} replaces the whole history with this one value.
 */
public record SalaryUpdateRequest(BigDecimal salary, Boolean allMonths) {
}
