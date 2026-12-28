package com.xpsb.eip.web;

import com.xpsb.eip.checkin.CheckInService;
import com.xpsb.eip.checkin.Difference;
import com.xpsb.eip.checkin.WrapUpService;
import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.service.BadRequestException;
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

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contract (Phase 13.4 part D): the check-in and wrap-up JSON, and marking one done. The rules are in CheckInIntegrationTest. */
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(CheckInController.class)
class CheckInControllerContractTest {

    private static final LocalDate MONDAY = LocalDate.of(2026, 12, 14);

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private CheckInService checkIns;
    @MockitoBean
    private WrapUpService wrapUps;

    private static BigDecimal money(String amount) {
        return new BigDecimal(amount);
    }

    @Test
    void theWeeksCard() throws Exception {
        when(checkIns.card()).thenReturn(new CheckInService.Card(new CheckInService.Week(MONDAY, MONDAY.plusDays(6),
                LocalDate.of(2026, 12, 19), false, money("7450.00"), List.of(new FlexibleMoneyService.Over("Home", money("2500.00"))), money("9300.00"), true,
                new Difference("Eat Out/Order", money("4000.00"), money("2100.00"), money("1900.00")),
                List.of(new CheckInService.HeadingOver("Shopping & Salon", money("6500.00"), false, money("350.00"))), money("1100.00"), null), null, 4));

        mvc.perform(get("/api/check-in"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.wrapUp").value(nullValue()))
                .andExpect(jsonPath("$.backupDaysAgo").value(4))
                .andExpect(jsonPath("$.week.start").value("2026-12-14"))
                .andExpect(jsonPath("$.week.end").value("2026-12-20"))
                .andExpect(jsonPath("$.week.lastEntry").value("2026-12-19"))
                .andExpect(jsonPath("$.week.everythingIn").value(false))
                .andExpect(jsonPath("$.week.spent").value(7450.00))
                .andExpect(jsonPath("$.week.overCommitments[0].category").value("Home"))
                .andExpect(jsonPath("$.week.overCommitments[0].amount").value(2500.00))
                .andExpect(jsonPath("$.week.allowed").value(9300.00))
                .andExpect(jsonPath("$.week.compared").value(true))
                .andExpect(jsonPath("$.week.above.category").value("Eat Out/Order"))
                .andExpect(jsonPath("$.week.above.amount").value(1900.00))
                .andExpect(jsonPath("$.week.headingOver[0].category").value("Shopping & Salon"))
                .andExpect(jsonPath("$.week.headingOver[0].budget").value(6500.00))
                .andExpect(jsonPath("$.week.headingOver[0].commitment").value(false))
                .andExpect(jsonPath("$.week.headingOver[0].over").value(350.00))
                .andExpect(jsonPath("$.week.perDay").value(1100.00))
                .andExpect(jsonPath("$.week.over").value(nullValue()));
    }

    @Test
    void aMonthsWrapUp() throws Exception {
        when(wrapUps.of(YearMonth.of(2026, 11))).thenReturn(new WrapUpService.WrapUp(YearMonth.of(2026, 11), LocalDate.of(2026, 12, 2),
                true, List.of("Bills"), new WrapUpService.Kept(money("28.5"), money("20.0"), money("8.5"), money("20.00"), null),
                money("3200.00"), true, List.of(new Difference("Groceries", money("4400.00"), money("5800.00"), money("-1400.00"))),
                List.of(new SetAsideService.MonthEnd(1L, "Phone", money("2500.00"), money("0.00"), money("17500.00"))), List.of("Transport")));

        mvc.perform(get("/api/wrap-up?month=2026-11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-11"))
                .andExpect(jsonPath("$.lastEntry").value("2026-12-02"))
                .andExpect(jsonPath("$.everythingIn").value(true))
                .andExpect(jsonPath("$.notRecorded[0]").value("Bills"))
                .andExpect(jsonPath("$.kept.pct").value(28.5))
                .andExpect(jsonPath("$.kept.investedPct").value(20.0))
                .andExpect(jsonPath("$.kept.unspentPct").value(8.5))
                .andExpect(jsonPath("$.kept.targetPct").value(20.00))
                .andExpect(jsonPath("$.flexibleLeft").value(3200.00))
                .andExpect(jsonPath("$.different[0].category").value("Groceries"))
                .andExpect(jsonPath("$.different[0].amount").value(-1400.00))
                .andExpect(jsonPath("$.setAsides[0].name").value("Phone"))
                .andExpect(jsonPath("$.setAsides[0].added").value(2500.00))
                .andExpect(jsonPath("$.setAsides[0].balance").value(17500.00))
                .andExpect(jsonPath("$.overBudget[0]").value("Transport"));

        mvc.perform(get("/api/wrap-up")).andExpect(status().isBadRequest());
        when(wrapUps.of(YearMonth.of(2026, 12))).thenThrow(new UnprocessableException("not over yet"));
        mvc.perform(get("/api/wrap-up?month=2026-12")).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void done_passesTheKindAndItsFirstDay() throws Exception {
        mvc.perform(post("/api/check-in/done").contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"week\",\"start\":\"2026-12-14\"}"))
                .andExpect(status().isNoContent());
        verify(checkIns).done("week", MONDAY);

        doThrow(new BadRequestException("a week starts on a Monday")).when(checkIns).done("week", MONDAY.plusDays(1));
        mvc.perform(post("/api/check-in/done").contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"week\",\"start\":\"2026-12-15\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.detail").value("a week starts on a Monday"));
        mvc.perform(post("/api/check-in/done").contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"week\",\"start\":\"soon\"}"))
                .andExpect(status().isBadRequest());
    }
}
