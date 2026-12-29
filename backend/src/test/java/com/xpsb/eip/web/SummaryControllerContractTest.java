package com.xpsb.eip.web;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.service.InvalidDateRangeException;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.service.model.ProjectionMeta;
import com.xpsb.eip.service.model.CategorySummary;
import com.xpsb.eip.service.model.SubcategorySummary;
import com.xpsb.eip.service.model.TrendPoint;
import jakarta.servlet.ServletException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Spec §6: per-endpoint JSON contract tests for the web layer. Service is
 * mocked — this asserts spec §3 field names, nesting, types (raw numbers, not
 * formatted strings), the currency field, and that bad input yields a 4xx.
 */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(SummaryController.class)
class SummaryControllerContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SummaryService summaryService;

    // ---- GET /api/months --------------------------------------------------

    @Test
    void months_returnsJsonStringArray() throws Exception {
        when(summaryService.months()).thenReturn(List.of("2025-03", "2025-04", "2026-06"));

        mvc.perform(get("/api/months"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0]").value("2025-03"))
                .andExpect(jsonPath("$[2]").value("2026-06"));
    }

    // ---- GET /api/summary/by-category ------------------------------------

    @Test
    void byCategory_matchesSpecShape() throws Exception {
        when(summaryService.byCategory(YearMonth.of(2026, 5))).thenReturn(
                new CategorySummary(new BigDecimal("48210.00"), List.of(
                        new CategorySummary.Item("Eat Out/Order", new BigDecimal("9120.00"), 22, new BigDecimal("18.9")))));

        mvc.perform(get("/api/summary/by-category").param("month", "2026-05"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-05"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.totalSpent").isNumber())          // raw number, not "₹48,210"
                .andExpect(jsonPath("$.totalSpent").value(48210.00))
                .andExpect(jsonPath("$.items").isArray())
                .andExpect(jsonPath("$.items[0].category").value("Eat Out/Order"))
                .andExpect(jsonPath("$.items[0].total").isNumber())
                .andExpect(jsonPath("$.items[0].total").value(9120.00))
                .andExpect(jsonPath("$.items[0].txnCount").isNumber())
                .andExpect(jsonPath("$.items[0].txnCount").value(22))
                .andExpect(jsonPath("$.items[0].pctOfTotal").isNumber())
                .andExpect(jsonPath("$.items[0].pctOfTotal").value(18.9));
    }

    @Test
    void byCategory_missingMonthParamIs400() throws Exception {
        mvc.perform(get("/api/summary/by-category")).andExpect(status().isBadRequest());
    }

    @Test
    void byCategory_blankMonthParamIs400() throws Exception {
        mvc.perform(get("/api/summary/by-category").param("month", "")).andExpect(status().isBadRequest());
    }

    // ---- GET /api/summary/budget-vs-actual -------------------------------

    @Test
    void budgetVsActual_completeMonth_matchesSpecShape() throws Exception {
        when(summaryService.projectionMeta(YearMonth.of(2026, 5)))
                .thenReturn(new ProjectionMeta(false, 31, 31));
        when(summaryService.budgetVsActual(YearMonth.of(2026, 5))).thenReturn(List.of(
                new BudgetVsActualItem("Groceries", new BigDecimal("5000.00"), new BigDecimal("5380.00"),
                        new BigDecimal("-380.00"), new BigDecimal("107.6"), GoalType.CAP, BudgetStatus.OVER,
                        new BigDecimal("5380.00"), new BigDecimal("107.6"), BudgetStatus.OVER, new BigDecimal("1500.00")),
                new BudgetVsActualItem("Investment", new BigDecimal("23000.00"), new BigDecimal("23000.00"),
                        new BigDecimal("0.00"), new BigDecimal("100.0"), GoalType.TARGET, BudgetStatus.MET,
                        new BigDecimal("23000.00"), new BigDecimal("100.0"), BudgetStatus.MET)));

        mvc.perform(get("/api/summary/budget-vs-actual").param("month", "2026-05"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-05"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.partialMonth").value(false))       // complete month
                .andExpect(jsonPath("$.daysElapsed").value(31))
                .andExpect(jsonPath("$.daysInMonth").value(31))
                .andExpect(jsonPath("$.lastEntry").doesNotExist())        // freshness: current month only
                .andExpect(jsonPath("$.behind").value(false))
                .andExpect(jsonPath("$.items[0].category").value("Groceries"))
                .andExpect(jsonPath("$.items[0].budget").isNumber())
                .andExpect(jsonPath("$.items[0].budget").value(5000.00))
                .andExpect(jsonPath("$.items[0].fromSetAsides").value(1500.00))   // left out of actual
                .andExpect(jsonPath("$.items[1].fromSetAsides").value(0.00))
                .andExpect(jsonPath("$.items[0].actual").value(5380.00))
                .andExpect(jsonPath("$.items[0].delta").isNumber())
                .andExpect(jsonPath("$.items[0].delta").value(-380.00))
                .andExpect(jsonPath("$.items[0].pctUsed").value(107.6))
                .andExpect(jsonPath("$.items[0].goalType").value("cap"))    // GoalType @JsonValue
                .andExpect(jsonPath("$.items[0].status").value("OVER"))
                .andExpect(jsonPath("$.items[0].projectedActual").value(5380.00))  // == actual
                .andExpect(jsonPath("$.items[0].projectedStatus").value("OVER"))
                .andExpect(jsonPath("$.items[0].commitment").value(false))   // 13.3: everyday budget
                .andExpect(jsonPath("$.items[1].goalType").value("target"))
                .andExpect(jsonPath("$.items[1].status").value("MET"))
                .andExpect(jsonPath("$.items[1].commitment").value(true))    // a fixed category's commitment
                .andExpect(jsonPath("$.items[0].attention").value("OVER"))
                .andExpect(jsonPath("$.items[1].attention").isEmpty())
                .andExpect(jsonPath("$.commitments.total").value(23000.00))
                .andExpect(jsonPath("$.commitments.paid").value(23000.00));
    }

    @Test
    void budgetVsActual_partialMonth_includesProjectionFields() throws Exception {
        when(summaryService.projectionMeta(YearMonth.of(2026, 7)))
                .thenReturn(new ProjectionMeta(true, 7, 31));
        when(summaryService.budgetVsActual(YearMonth.of(2026, 7))).thenReturn(List.of(
                new BudgetVsActualItem("Eat Out/Order", new BigDecimal("8000.00"), new BigDecimal("2100.00"),
                        new BigDecimal("5900.00"), new BigDecimal("26.3"), GoalType.CAP, BudgetStatus.UNDER,
                        new BigDecimal("9300.00"), new BigDecimal("116.3"), BudgetStatus.OVER)));

        mvc.perform(get("/api/summary/budget-vs-actual").param("month", "2026-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.partialMonth").value(true))
                .andExpect(jsonPath("$.daysElapsed").value(7))
                .andExpect(jsonPath("$.daysInMonth").value(31))
                .andExpect(jsonPath("$.items[0].actual").value(2100.00))    // actual-to-date
                .andExpect(jsonPath("$.items[0].status").value("UNDER"))
                .andExpect(jsonPath("$.items[0].projectedActual").isNumber())
                .andExpect(jsonPath("$.items[0].projectedActual").value(9300.00))
                .andExpect(jsonPath("$.items[0].projectedPctUsed").value(116.3))
                .andExpect(jsonPath("$.items[0].projectedStatus").value("OVER"))   // on pace to breach
                .andExpect(jsonPath("$.items[0].attention").value("HEADING_OVER"))
                .andExpect(jsonPath("$.commitments").isEmpty());
    }

    @Test
    void budgetVsActual_behind_carriesTheLastEntry() throws Exception {
        when(summaryService.projectionMeta(YearMonth.of(2026, 7))).thenReturn(new ProjectionMeta(true, 5, 31,
                LocalDate.of(2026, 7, 5), LocalDate.of(2026, 7, 5), 8, true));
        when(summaryService.budgetVsActual(YearMonth.of(2026, 7))).thenReturn(List.of());

        mvc.perform(get("/api/summary/budget-vs-actual").param("month", "2026-07"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.daysElapsed").value(5))
                .andExpect(jsonPath("$.lastEntry").value("2026-07-05"))
                .andExpect(jsonPath("$.behindDays").value(8))
                .andExpect(jsonPath("$.behind").value(true));
    }

    @Test
    void budgetVsActual_withoutAMonth_isTheServersCurrentMonth() throws Exception {
        // Review fix: Home asks without a month, so the server's clock decides what "this month" is.
        when(summaryService.currentMonth()).thenReturn(YearMonth.of(2026, 7));
        when(summaryService.projectionMeta(YearMonth.of(2026, 7))).thenReturn(new ProjectionMeta(true, 5, 31,
                LocalDate.of(2026, 7, 5), LocalDate.of(2026, 7, 5), 8, true));
        when(summaryService.budgetVsActual(YearMonth.of(2026, 7))).thenReturn(List.of());

        mvc.perform(get("/api/summary/budget-vs-actual"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-07"))
                .andExpect(jsonPath("$.partialMonth").value(true));
        mvc.perform(get("/api/summary/budget-vs-actual").param("month", "2026-13")).andExpect(status().isBadRequest());
    }

    // ---- GET /api/summary/trend ------------------------------------------

    @Test
    void trend_matchesSpecShape() throws Exception {
        when(summaryService.trend(YearMonth.of(2025, 3), YearMonth.of(2026, 6))).thenReturn(List.of(
                new TrendPoint("2025-03", new BigDecimal("41200.00"), new BigDecimal("23000.00"))));

        mvc.perform(get("/api/summary/trend").param("from", "2025-03").param("to", "2026-06"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.from").value("2025-03"))
                .andExpect(jsonPath("$.to").value("2026-06"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.points").isArray())
                .andExpect(jsonPath("$.points[0].month").value("2025-03"))
                .andExpect(jsonPath("$.points[0].totalSpent").isNumber())
                .andExpect(jsonPath("$.points[0].totalSpent").value(41200.00))
                .andExpect(jsonPath("$.points[0].totalInvested").isNumber())
                .andExpect(jsonPath("$.points[0].totalInvested").value(23000.00));
    }

    @Test
    void trend_missingParamsIs400() throws Exception {
        mvc.perform(get("/api/summary/trend")).andExpect(status().isBadRequest());
    }

    @Test
    void trend_fromAfterToIs400_not500() throws Exception {
        // Service rejects an inverted range; the advice must surface it as 400, not 500.
        when(summaryService.trend(any(), any()))
                .thenThrow(new InvalidDateRangeException("'from' must not be after 'to'"));

        mvc.perform(get("/api/summary/trend").param("from", "2026-06").param("to", "2025-03"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void trend_genericIllegalArgumentIsNotMaskedAs400() {
        // A plain IllegalArgumentException (stand-in for an internal/library bug)
        // must NOT be caught by the advice. MockMvc rethrows unhandled exceptions
        // rather than rendering a response, so we assert it propagates (a real
        // container turns this into a 500) — proving it is never masked as 400.
        when(summaryService.trend(any(), any()))
                .thenThrow(new IllegalArgumentException("boom from somewhere internal"));

        assertThatThrownBy(() ->
                mvc.perform(get("/api/summary/trend").param("from", "2025-03").param("to", "2026-06")))
                .isInstanceOf(ServletException.class)
                .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    // ---- GET /api/summary/by-subcategory (Phase 2.5) ----------------------

    @Test
    void bySubcategory_matchesSpecShape_andSerializesTheNullBucket() throws Exception {
        when(summaryService.bySubcategory(YearMonth.of(2026, 7), "Eat Out/Order", "expense"))
                .thenReturn(new SubcategorySummary(new BigDecimal("1234.00"), List.of(
                        new SubcategorySummary.Item("Restaurant", new BigDecimal("900.00"), 7, new BigDecimal("72.9")),
                        new SubcategorySummary.Item("Snacks/Beverages", new BigDecimal("234.00"), 5, new BigDecimal("19.0")),
                        new SubcategorySummary.Item(null, new BigDecimal("100.00"), 1, new BigDecimal("8.1")))));

        mvc.perform(get("/api/summary/by-subcategory")
                        .param("month", "2026-07").param("category", "Eat Out/Order").param("txnType", "expense"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-07"))
                .andExpect(jsonPath("$.category").value("Eat Out/Order"))
                .andExpect(jsonPath("$.txnType").value("expense"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.total").value(1234.00))
                .andExpect(jsonPath("$.items[0].subcategory").value("Restaurant"))
                .andExpect(jsonPath("$.items[0].pctOfCategory").value(72.9))
                .andExpect(jsonPath("$.items[0].txnCount").value(7))
                // the "(uncategorized)" bucket is serialized as an explicit null, never dropped
                .andExpect(jsonPath("$.items[2]").exists())
                .andExpect(jsonPath("$.items[2].subcategory").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(jsonPath("$.items[2].total").value(100.00));
    }

    @Test
    void bySubcategory_missingCategoryIs400() throws Exception {
        mvc.perform(get("/api/summary/by-subcategory").param("month", "2026-07"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bySubcategory_blankCategoryIs400ViaService() throws Exception {
        when(summaryService.bySubcategory(any(), any(), any()))
                .thenThrow(new com.xpsb.eip.service.BadRequestException("category must not be blank"));

        mvc.perform(get("/api/summary/by-subcategory").param("month", "2026-07").param("category", ""))
                .andExpect(status().isBadRequest());
    }
}
