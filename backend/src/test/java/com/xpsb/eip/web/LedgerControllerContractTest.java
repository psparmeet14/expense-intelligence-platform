package com.xpsb.eip.web;

import com.xpsb.eip.ledger.LedgerService;
import com.xpsb.eip.service.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract (Phase 11): the /api/ledger JSON shape and query-param mapping. Service mocked; the
 * line rules live in LedgerServiceIntegrationTest.
 */
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(LedgerController.class)
class LedgerControllerContractTest {

    private static final UUID TXN = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private LedgerService ledger;

    @Test
    void returnsLinesTotalsAndDayTotals() throws Exception {
        Map<LocalDate, BigDecimal> days = new LinkedHashMap<>();
        days.put(LocalDate.of(2026, 12, 6), new BigDecimal("435.00"));
        when(ledger.page(any())).thenReturn(new LedgerService.Page(0, 50, true, 120,
                new BigDecimal("1312.40"), new BigDecimal("15000.00"), days, List.of(
                new LedgerService.Line("i7", TXN, LocalDate.of(2026, 12, 6), "juice", new BigDecimal("35.00"),
                        "expense", "Eat Out/Order", "Beverages", null, true, "sandwich (140) + juice (35)", 4L, "Festivals", 7L, true))));

        mvc.perform(get("/api/ledger"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasMore").value(true))
                .andExpect(jsonPath("$.count").value(120))
                .andExpect(jsonPath("$.totalSpent").value(1312.40))
                .andExpect(jsonPath("$.totalInvested").value(15000.00))
                .andExpect(jsonPath("$.dayTotals['2026-12-06']").value(435.00))
                .andExpect(jsonPath("$.lines[0].id").value("i7"))
                .andExpect(jsonPath("$.lines[0].date").value("2026-12-06"))
                .andExpect(jsonPath("$.lines[0].label").value("juice"))
                .andExpect(jsonPath("$.lines[0].splitItem").value(true))
                .andExpect(jsonPath("$.lines[0].entry").value("sandwich (140) + juice (35)"))
                .andExpect(jsonPath("$.lines[0].itemId").value(7))
                .andExpect(jsonPath("$.lines[0].app").value(true));
    }

    @Test
    void mapsQueryParams() throws Exception {
        when(ledger.page(any())).thenReturn(new LedgerService.Page(1, 20, false, 0,
                BigDecimal.ZERO, BigDecimal.ZERO, Map.of(), List.of()));

        mvc.perform(get("/api/ledger").param("page", "1").param("size", "20").param("month", "2026-12")
                        .param("category", "Bills").param("q", "juice"))
                .andExpect(status().isOk());

        verify(ledger).page(new LedgerService.Query(1, 20, YearMonth.of(2026, 12), "Bills", "juice"));
    }

    @Test
    void badMonth_is400() throws Exception {
        mvc.perform(get("/api/ledger").param("month", "2026-13"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void serviceValidation_is400ProblemDetail() throws Exception {
        when(ledger.page(any())).thenThrow(new BadRequestException("size must be between 1 and 200"));

        mvc.perform(get("/api/ledger").param("size", "500"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("size must be between 1 and 200"));
    }
}
