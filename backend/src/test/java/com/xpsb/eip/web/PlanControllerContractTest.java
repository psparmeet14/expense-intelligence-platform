package com.xpsb.eip.web;

import com.xpsb.eip.plan.FlexibleMoneyService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.YearMonth;

import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contract (Phase 13.3): the /api/plan JSON shape. The figures live in FlexibleMoneyServiceTest. Invented amounts. */
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(PlanController.class)
class PlanControllerContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private FlexibleMoneyService flexibleMoney;

    @Test
    void get_returnsThePlansSummaryLine() throws Exception {
        when(flexibleMoney.plan()).thenReturn(new FlexibleMoneyService.PlanSummary(YearMonth.of(2026, 12),
                new BigDecimal("100000.00"), true, new BigDecimal("52000.00"), new BigDecimal("7000.00"),
                new BigDecimal("41000.00"), new BigDecimal("1322.58"), new BigDecimal("27000.00"), new BigDecimal("27.0"),
                new BigDecimal("20.00"), new BigDecimal("44000.00"), new BigDecimal("3000.00")));

        mvc.perform(get("/api/plan"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-12"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.salary").value(100000.00))
                .andExpect(jsonPath("$.commitmentsSet").value(true))
                .andExpect(jsonPath("$.commitments").value(52000.00))
                .andExpect(jsonPath("$.setAsides").value(7000.00))
                .andExpect(jsonPath("$.flexible").value(41000.00))
                .andExpect(jsonPath("$.flexiblePerDay").value(1322.58))
                .andExpect(jsonPath("$.keeps").value(27000.00))
                .andExpect(jsonPath("$.keepsPct").value(27.0))
                .andExpect(jsonPath("$.savingsTargetPct").value(20.00))
                .andExpect(jsonPath("$.everydayBudgets").value(44000.00))
                .andExpect(jsonPath("$.everydayOver").value(3000.00));
    }
}
