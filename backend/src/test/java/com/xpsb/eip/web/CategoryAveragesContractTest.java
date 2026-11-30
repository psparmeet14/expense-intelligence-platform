package com.xpsb.eip.web;

import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.model.CategoryAverages;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contract (Phase 3.2): both windows + both statistics, the partial month named, Investment separated. */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(SummaryController.class)
class CategoryAveragesContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SummaryService summaryService;

    @Test
    void matchesSpecShape() throws Exception {
        when(summaryService.categoryAverages()).thenReturn(new CategoryAverages(
                new CategoryAverages.Window("2025-07", "2026-06", 12),
                new CategoryAverages.Window("2025-03", "2026-06", 16),
                "2026-07",
                List.of(new CategoryAverages.Item("Groceries",
                        new BigDecimal("3450.00"), new BigDecimal("3200.00"),
                        new BigDecimal("3100.00"), new BigDecimal("3050.00"),
                        new BigDecimal("3000.00"), new BigDecimal("15.0"), 12)),
                new CategoryAverages.Item("Investment",
                        new BigDecimal("23000.00"), new BigDecimal("23000.00"),
                        new BigDecimal("23000.00"), new BigDecimal("23000.00"),
                        new BigDecimal("23000.00"), new BigDecimal("0.0"), 12)));

        mvc.perform(get("/api/summary/category-averages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.window12.months").value(12))
                .andExpect(jsonPath("$.windowAll.from").value("2025-03"))
                .andExpect(jsonPath("$.windowAll.months").value(16))
                .andExpect(jsonPath("$.excludedPartialMonth").value("2026-07"))
                .andExpect(jsonPath("$.categories[0].category").value("Groceries"))
                .andExpect(jsonPath("$.categories[0].avg12").value(3450.00))
                .andExpect(jsonPath("$.categories[0].median12").value(3200.00))
                .andExpect(jsonPath("$.categories[0].avg12VsBudgetPct").value(15.0))
                .andExpect(jsonPath("$.categories[0].activeMonths12").value(12))
                .andExpect(jsonPath("$.investment.category").value("Investment"))
                .andExpect(jsonPath("$.investment.avg12").value(23000.00));
    }
}
