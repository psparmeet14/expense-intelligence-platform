package com.xpsb.eip.web;

import com.xpsb.eip.budget.BudgetService;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.service.UnprocessableException;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract (Phase 10): the /api/budgets JSON shape and the PUT → service mapping. Service mocked;
 * the versioning rules live in BudgetServiceIntegrationTest, the owner-only rule in
 * ApiSecurityEnabledTest.
 */
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(BudgetController.class)
class BudgetControllerContractTest {

    private static final BudgetService.Settings SETTINGS = new BudgetService.Settings(YearMonth.of(2026, 12), List.of(
            new BudgetService.Setting("Eat Out/Order", GoalType.CAP, new BigDecimal("10000.00"), LocalDate.of(2025, 3, 1),
                    new BigDecimal("6250.00"), new BigDecimal("6500.00"), false),
            new BudgetService.Setting("Investment", GoalType.TARGET, new BigDecimal("25000.00"), LocalDate.of(2026, 12, 1),
                    new BigDecimal("15000.00"), null, true),
            new BudgetService.Setting("Utilities", GoalType.CAP, null, null, null, null, true)), false);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private BudgetService budgetService;

    @Test
    void get_returnsEveryCategory_withGoalTypeAndSinceMonth() throws Exception {
        when(budgetService.current()).thenReturn(SETTINGS);

        mvc.perform(get("/api/budgets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-12"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.items[0].category").value("Eat Out/Order"))
                .andExpect(jsonPath("$.items[0].goalType").value("cap"))
                .andExpect(jsonPath("$.items[0].budget").value(10000.00))
                .andExpect(jsonPath("$.items[0].since").value("2025-03"))
                .andExpect(jsonPath("$.items[0].typical").value(6250.00))
                .andExpect(jsonPath("$.items[2].typical").isEmpty())
                .andExpect(jsonPath("$.items[0].suggested").value(6500.00))
                .andExpect(jsonPath("$.items[1].suggested").isEmpty())
                .andExpect(jsonPath("$.items[1].goalType").value("target"))
                .andExpect(jsonPath("$.items[2].budget").isEmpty())
                .andExpect(jsonPath("$.items[2].since").isEmpty())
                .andExpect(jsonPath("$.items[0].commitment").value(false))
                .andExpect(jsonPath("$.items[1].commitment").value(true))
                .andExpect(jsonPath("$.commitmentsSet").value(false))
                .andExpect(jsonPath("$.commitmentsTotal").value(25000.00))   // the one without a budget adds nothing
                .andExpect(jsonPath("$.everydayTotal").value(10000.00));
    }

    @Test
    @SuppressWarnings("unchecked")
    void put_passesEachItemThrough_nullMeaningRemove() throws Exception {
        when(budgetService.update(any(), anyBoolean())).thenReturn(SETTINGS);

        mvc.perform(put("/api/budgets").contentType(MediaType.APPLICATION_JSON).content("""
                        {"budgets":[{"category":"Eat Out/Order","budget":12000},{"category":"Bills","budget":null}]}"""))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-12"));

        ArgumentCaptor<List<BudgetService.Change>> captor = ArgumentCaptor.forClass(List.class);
        verify(budgetService).update(captor.capture(), eq(false));
        assertThat(captor.getValue()).containsExactly(
                new BudgetService.Change("Eat Out/Order", new BigDecimal("12000")),
                new BudgetService.Change("Bills", null));
    }

    @Test
    void put_fromTheCommitmentsSection_marksThemSet() throws Exception {
        when(budgetService.update(any(), anyBoolean())).thenReturn(SETTINGS);

        mvc.perform(put("/api/budgets").contentType(MediaType.APPLICATION_JSON).content("""
                        {"budgets":[{"category":"Rent","budget":12000}],"commitments":true}"""))
                .andExpect(status().isOk());

        verify(budgetService).update(List.of(new BudgetService.Change("Rent", new BigDecimal("12000"))), true);
    }

    @Test
    void put_domainViolation_is422ProblemDetail() throws Exception {
        when(budgetService.update(any(), anyBoolean())).thenThrow(new UnprocessableException("unknown category 'Coffee'"));

        mvc.perform(put("/api/budgets").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"budgets\":[{\"category\":\"Coffee\",\"budget\":100}]}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("unknown category 'Coffee'"));
    }
}
