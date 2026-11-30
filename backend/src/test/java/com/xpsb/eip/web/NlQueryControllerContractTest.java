package com.xpsb.eip.web;

import com.xpsb.eip.query.NlQueryResult;
import com.xpsb.eip.query.NlQueryService;
import com.xpsb.eip.query.ToolInvocation;
import org.junit.jupiter.api.Test;
import org.springframework.ai.retry.NonTransientAiException;
import org.springframework.ai.retry.TransientAiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;
import java.util.Map;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract (Phase 4): the /api/query JSON shape — answer + tool trace — and 400 on a blank
 * question. Service mocked; the live-profile-absent (503) path is its own class so the
 * ObjectProvider is genuinely empty.
 */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(NlQueryController.class)
class NlQueryControllerContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private NlQueryService nlQueryService;

    @Test
    void validQuestion_returns200_withAnswerAndToolTrace() throws Exception {
        when(nlQueryService.answer(anyString())).thenReturn(new NlQueryResult(
                "In May 2026, Groceries was ₹4,260.",
                List.of(new ToolInvocation("category_breakdown", Map.of("month", "2026-05")))));

        mvc.perform(post("/api/query").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"groceries in may 2026?\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.answer").value("In May 2026, Groceries was ₹4,260."))
                .andExpect(jsonPath("$.toolsUsed[0].tool").value("category_breakdown"))
                .andExpect(jsonPath("$.toolsUsed[0].params.month").value("2026-05"));
    }

    @Test
    void blankQuestion_is400() throws Exception {
        mvc.perform(post("/api/query").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"  \"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingQuestion_is400() throws Exception {
        mvc.perform(post("/api/query").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    // Phase 9: a provider failure (retired model, no credits) is an upstream outage — 503 with
    // a stable sentence, and the provider's own message never reaches the client.
    @Test
    void providerFailure_is503_withoutLeakingProviderMessage() throws Exception {
        when(nlQueryService.answer(anyString())).thenThrow(new NonTransientAiException(
                "HTTP 429 - You have no credits remaining."));

        mvc.perform(post("/api/query").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"groceries in may 2026?\"}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.detail").value(
                        "The AI service is unavailable right now — please try again later."));
    }

    @Test
    void transientProviderFailure_afterRetries_is503() throws Exception {
        when(nlQueryService.answer(anyString())).thenThrow(new TransientAiException("timeout"));

        mvc.perform(post("/api/query").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"groceries in may 2026?\"}"))
                .andExpect(status().isServiceUnavailable());
    }
}
