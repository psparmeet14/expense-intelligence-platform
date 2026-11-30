package com.xpsb.eip.web;

import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.model.CategoryTotals;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contract (Phase 4.1): both scope forms map, and month⊕range is enforced (400) at the edge. */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(SummaryController.class)
class CategoryTotalsContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SummaryService summaryService;

    @Test
    void monthForm_returnsBreakdownAndGrandTotal() throws Exception {
        when(summaryService.categoryTotals(any(), any(), any(), anyBoolean())).thenReturn(new CategoryTotals(
                new CategoryTotals.Scope("2026-05", null, null), "expense",
                List.of(new CategoryTotals.Line("Groceries", new BigDecimal("3450.00")),
                        new CategoryTotals.Line("Transport", new BigDecimal("9800.00"))),
                new BigDecimal("13250.00")));

        mvc.perform(get("/api/summary/total").param("categories", "Groceries,Transport").param("month", "2026-05"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope.month").value("2026-05"))
                .andExpect(jsonPath("$.scope.from").doesNotExist())   // NON_NULL omits the unused form
                .andExpect(jsonPath("$.breakdown[1].category").value("Transport"))
                .andExpect(jsonPath("$.breakdown[1].total").value(9800.00))
                .andExpect(jsonPath("$.grandTotal").value(13250.00));
    }

    @Test
    void rangeForm_ok() throws Exception {
        when(summaryService.categoryTotals(any(), any(), any(), anyBoolean())).thenReturn(new CategoryTotals(
                new CategoryTotals.Scope(null, "2025-07", "2026-06"), "expense",
                List.of(new CategoryTotals.Line("Groceries", new BigDecimal("40000.00"))),
                new BigDecimal("40000.00")));

        mvc.perform(get("/api/summary/total").param("categories", "Groceries")
                        .param("from", "2025-07").param("to", "2026-06"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scope.from").value("2025-07"))
                .andExpect(jsonPath("$.scope.month").doesNotExist());
    }

    @Test
    void bothMonthAndRange_is400() throws Exception {
        mvc.perform(get("/api/summary/total").param("categories", "Groceries")
                        .param("month", "2026-05").param("from", "2025-07"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void noScope_is400() throws Exception {
        mvc.perform(get("/api/summary/total").param("categories", "Groceries"))
                .andExpect(status().isBadRequest());
    }
}
