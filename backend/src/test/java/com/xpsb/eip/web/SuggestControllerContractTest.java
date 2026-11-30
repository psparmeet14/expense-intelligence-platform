package com.xpsb.eip.web;

import com.xpsb.eip.categorization.CategorySuggestion;
import com.xpsb.eip.suggest.SuggestResult;
import com.xpsb.eip.suggest.SuggestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Phase 3 suggest contract: ranked shape + preselect flag; and the always-200 degrade path. */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(SuggestController.class)
class SuggestControllerContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SuggestService suggestService;

    @Test
    void suggest_returnsRankedShape_withSourceAndPreselect() throws Exception {
        when(suggestService.suggest("uber ride to office")).thenReturn(new SuggestResult(
                List.of(new CategorySuggestion("Transport", "Ride-hailing", BigDecimal.ONE)),
                "RULE", true));

        mvc.perform(post("/api/categorization/suggest").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"uber ride to office\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("RULE"))
                .andExpect(jsonPath("$.preselect").value(true))
                .andExpect(jsonPath("$.suggestions[0].category").value("Transport"))
                .andExpect(jsonPath("$.suggestions[0].subcategory").value("Ride-hailing"));
    }

    @Test
    void suggest_degradeIsStill200_emptyWithNullSource() throws Exception {
        // rule miss + no LLM (or a timeout) — the endpoint never errors (spec invariant 3)
        when(suggestService.suggest("mystery")).thenReturn(SuggestResult.none());

        mvc.perform(post("/api/categorization/suggest").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"mystery\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value(nullValue()))
                .andExpect(jsonPath("$.preselect").value(false))
                .andExpect(jsonPath("$.suggestions").isEmpty());
    }
}
