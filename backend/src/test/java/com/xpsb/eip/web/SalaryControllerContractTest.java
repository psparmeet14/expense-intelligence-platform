package com.xpsb.eip.web;

import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.salary.SalaryMonthService;
import com.xpsb.eip.salary.SalaryService;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.setaside.SetAsideService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract (Phase 12): /api/salary and /api/salary/month JSON shapes and the PUT mapping.
 * Services mocked; the rules live in SalaryServiceIntegrationTest and SalaryMonthServiceTest.
 */
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(SalaryController.class)
class SalaryControllerContractTest {

    private static final YearMonth DEC = YearMonth.of(2026, 12);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SalaryService salary;
    @MockitoBean
    private SalaryMonthService months;

    @Test
    void get_returnsSalaryAndSinceMonth() throws Exception {
        when(salary.current()).thenReturn(new SalaryService.Setting(DEC, new BigDecimal("100000.00"), LocalDate.of(2025, 3, 1)));

        mvc.perform(get("/api/salary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-12"))
                .andExpect(jsonPath("$.salary").value(100000.00))
                .andExpect(jsonPath("$.since").value("2025-03"));
    }

    @Test
    void put_passesAmountAndScope() throws Exception {
        when(salary.set(any(), anyBoolean())).thenReturn(new SalaryService.Setting(DEC, new BigDecimal("125000.00"), DEC.atDay(1)));

        mvc.perform(put("/api/salary").contentType(MediaType.APPLICATION_JSON).content("{\"salary\":125000,\"allMonths\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.since").value("2026-12"));
        verify(salary).set(new BigDecimal("125000"), true);

        mvc.perform(put("/api/salary").contentType(MediaType.APPLICATION_JSON).content("{\"salary\":125000}"))
                .andExpect(status().isOk());
        verify(salary).set(new BigDecimal("125000"), false);   // allMonths omitted → this month on
    }

    @Test
    void put_invalidSalary_is422() throws Exception {
        when(salary.set(any(), anyBoolean())).thenThrow(new UnprocessableException("salary must be more than zero"));

        mvc.perform(put("/api/salary").contentType(MediaType.APPLICATION_JSON).content("{\"salary\":0}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("salary must be more than zero"));
    }

    @Test
    void month_returnsTheCardFigures() throws Exception {
        when(months.month(DEC)).thenReturn(new SalaryMonthService.MonthView(DEC, true, new BigDecimal("100000.00"),
                new BigDecimal("44500.00"), new BigDecimal("20000.00"), new BigDecimal("35500.00"),
                new BigDecimal("55500.00"), new BigDecimal("55.5"), new BigDecimal("20.00"), 26, 31, true,
                new BigDecimal("52000.00"),
                List.of(new FlexibleMoneyService.Commitment("Rent", new BigDecimal("12000.00"), new BigDecimal("12000.00"))),
                new BigDecimal("7000.00"), List.of(new SetAsideService.Line(1L, "Phone", new BigDecimal("4000.00"))),
                new BigDecimal("6000.00"), List.of(new SetAsideService.Line(1L, "Phone", new BigDecimal("6000.00"))),
                new BigDecimal("41000.00"), new BigDecimal("11800.00"),
                List.of(new FlexibleMoneyService.Over("Utilities", new BigDecimal("600.00"))), new BigDecimal("28600.00"),
                new BigDecimal("1100.00"), new BigDecimal("25000.00"), new BigDecimal("7632.26"),
                LocalDate.of(2026, 12, 3), 3, true));

        mvc.perform(get("/api/salary/month").param("month", "2026-12"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-12"))
                .andExpect(jsonPath("$.current").value(true))
                .andExpect(jsonPath("$.left").value(35500.00))
                .andExpect(jsonPath("$.kept").value(55500.00))
                .andExpect(jsonPath("$.keptPct").value(55.5))
                .andExpect(jsonPath("$.leftPct").doesNotExist())
                .andExpect(jsonPath("$.daysLeft").value(26))
                .andExpect(jsonPath("$.commitmentsSet").value(true))
                .andExpect(jsonPath("$.commitments").value(52000.00))
                .andExpect(jsonPath("$.commitmentItems[0].category").value("Rent"))
                .andExpect(jsonPath("$.commitmentItems[0].paid").value(12000.00))
                .andExpect(jsonPath("$.setAsides").value(7000.00))
                .andExpect(jsonPath("$.setAsideItems[0].name").value("Phone"))
                .andExpect(jsonPath("$.setAsideItems[0].amount").value(4000.00))
                .andExpect(jsonPath("$.paidFromSetAsides").value(6000.00))
                .andExpect(jsonPath("$.paidFromItems[0].name").value("Phone"))
                .andExpect(jsonPath("$.flexible").value(41000.00))
                .andExpect(jsonPath("$.everydaySpent").value(11800.00))
                .andExpect(jsonPath("$.overCommitments[0].category").value("Utilities"))
                .andExpect(jsonPath("$.overCommitments[0].amount").value(600.00))
                .andExpect(jsonPath("$.flexibleLeft").value(28600.00))
                .andExpect(jsonPath("$.committed").doesNotExist())
                .andExpect(jsonPath("$.spendable").doesNotExist())
                .andExpect(jsonPath("$.perDay").value(1100.00))
                .andExpect(jsonPath("$.typicalMonth").value(25000.00))
                .andExpect(jsonPath("$.projectedLeft").value(7632.26))
                .andExpect(jsonPath("$.lastEntry").value("2026-12-03"))
                .andExpect(jsonPath("$.behindDays").value(3))
                .andExpect(jsonPath("$.behind").value(true));
    }

    @Test
    void month_withoutOne_isTheServersCurrentMonth_andAMalformedOneIs400() throws Exception {
        // Review fix: Home asks without a month, so the server's clock decides what "this month" is.
        when(months.currentMonth()).thenReturn(DEC);
        when(months.month(DEC)).thenReturn(new SalaryMonthService.MonthView(DEC, true, new BigDecimal("100000.00"),
                new BigDecimal("44500.00"), new BigDecimal("20000.00"), new BigDecimal("35500.00"),
                new BigDecimal("55500.00"), new BigDecimal("55.5"), new BigDecimal("20.00"), 26, 31, false,
                new BigDecimal("52000.00"), List.of(), new BigDecimal("0.00"), List.of(), new BigDecimal("0.00"), List.of(),
                null, null, null, null, null, null, null, LocalDate.of(2026, 12, 3), 3, true));

        mvc.perform(get("/api/salary/month"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-12"))
                .andExpect(jsonPath("$.current").value(true));
        mvc.perform(get("/api/salary/month").param("month", "2026-13")).andExpect(status().isBadRequest());
    }
}
