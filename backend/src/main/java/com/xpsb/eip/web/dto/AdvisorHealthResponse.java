package com.xpsb.eip.web.dto;

import com.xpsb.eip.advisor.SavingsHealth;
import com.xpsb.eip.advisor.SpendingRecap;

/** The financial-health header payload: savings health + the essential/discretionary split. */
public record AdvisorHealthResponse(SavingsHealth savings, SpendingRecap spending) {
}
