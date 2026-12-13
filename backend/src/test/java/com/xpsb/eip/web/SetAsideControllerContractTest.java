package com.xpsb.eip.web;

import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.setaside.SetAsideService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract (Phase 13.3): the /api/set-asides JSON shape and the request → service mapping.
 * Service mocked; the balance rules live in SetAsideServiceIntegrationTest, the owner-only
 * rule in ApiSecurityEnabledTest. Invented amounts.
 */
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(SetAsideController.class)
class SetAsideControllerContractTest {

    private static final SetAsideService.Overview OVERVIEW = new SetAsideService.Overview(YearMonth.of(2026, 12), List.of(
            new SetAsideService.Item(3L, "Phone", new BigDecimal("4000.00"), new BigDecimal("60000.00"),
                    YearMonth.of(2026, 4), null, new BigDecimal("36000.00"), BigDecimal.ZERO.setScale(2),
                    new BigDecimal("36000.00")),
            new SetAsideService.Item(5L, "Trip", null, null, YearMonth.of(2026, 1), YearMonth.of(2026, 11),
                    new BigDecimal("20000.00"), new BigDecimal("18500.00"), new BigDecimal("1500.00"))),
            new BigDecimal("4000.00"), new SetAsideService.Suggestion(new BigDecimal("6500.00"), 12));

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SetAsideService setAsideService;

    @Test
    void get_returnsEachSetAside_withItsBalance_andTheSuggestion() throws Exception {
        when(setAsideService.overview()).thenReturn(OVERVIEW);

        mvc.perform(get("/api/set-asides"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-12"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.items[0].id").value(3))
                .andExpect(jsonPath("$.items[0].name").value("Phone"))
                .andExpect(jsonPath("$.items[0].monthlyAmount").value(4000.00))
                .andExpect(jsonPath("$.items[0].target").value(60000.00))
                .andExpect(jsonPath("$.items[0].since").value("2026-04"))
                .andExpect(jsonPath("$.items[0].closedFrom").isEmpty())
                .andExpect(jsonPath("$.items[0].balance").value(36000.00))
                .andExpect(jsonPath("$.items[1].monthlyAmount").isEmpty())
                .andExpect(jsonPath("$.items[1].target").isEmpty())
                .andExpect(jsonPath("$.items[1].closedFrom").value("2026-11"))
                .andExpect(jsonPath("$.items[1].saved").value(20000.00))
                .andExpect(jsonPath("$.items[1].paid").value(18500.00))
                .andExpect(jsonPath("$.monthlyTotal").value(4000.00))
                .andExpect(jsonPath("$.suggestion.monthly").value(6500.00))
                .andExpect(jsonPath("$.suggestion.months").value(12));
    }

    @Test
    void get_withoutHistory_hasNoSuggestion() throws Exception {
        when(setAsideService.overview()).thenReturn(new SetAsideService.Overview(YearMonth.of(2026, 12), List.of(),
                BigDecimal.ZERO.setScale(2), null));

        mvc.perform(get("/api/set-asides"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty())
                .andExpect(jsonPath("$.suggestion").isEmpty());
    }

    @Test
    void post_creates_andAnswersWithTheList() throws Exception {
        when(setAsideService.create(any())).thenReturn(OVERVIEW);

        mvc.perform(post("/api/set-asides").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Phone\",\"monthlyAmount\":4000,\"target\":60000}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.items[0].name").value("Phone"));

        verify(setAsideService).create(new SetAsideService.Draft("Phone", new BigDecimal("4000"), new BigDecimal("60000")));
    }

    @Test
    void put_changesOne_targetNullMeaningNone() throws Exception {
        when(setAsideService.change(eq(3L), any())).thenReturn(OVERVIEW);

        mvc.perform(put("/api/set-asides/3").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Phone\",\"monthlyAmount\":5000,\"target\":null}"))
                .andExpect(status().isOk());

        verify(setAsideService).change(3L, new SetAsideService.Draft("Phone", new BigDecimal("5000"), null));
    }

    @Test
    void close_isAPost() throws Exception {
        when(setAsideService.close(5L)).thenReturn(OVERVIEW);

        mvc.perform(post("/api/set-asides/5/close"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[1].closedFrom").value("2026-11"));
    }

    @Test
    void errors_areProblemDetails() throws Exception {
        when(setAsideService.close(9L)).thenThrow(new NotFoundException("no set-aside 9"));
        when(setAsideService.create(any())).thenThrow(new ConflictException("a set-aside named 'Phone' already exists"));

        mvc.perform(post("/api/set-asides/9/close"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("no set-aside 9"));
        mvc.perform(post("/api/set-asides").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"phone\",\"monthlyAmount\":4000}"))
                .andExpect(status().isConflict());
    }
}
