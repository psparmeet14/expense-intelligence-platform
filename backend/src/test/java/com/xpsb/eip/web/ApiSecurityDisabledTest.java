package com.xpsb.eip.web;

import com.xpsb.eip.config.CorsConfig;
import com.xpsb.eip.entry.TransactionCreateService;
import com.xpsb.eip.security.SecurityConfig;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TransactionQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pins the "local dev unchanged" contract with the toggle OFF (the default): the open
 * chain permits everything, no CSRF, and {@code /api/auth/me} reports a synthetic owner
 * so the SPA never renders a login. Filters are ON here — that's the point: the open
 * chain itself is what keeps dev friction-free, not the absence of security.
 */
@WebMvcTest(controllers = {TransactionController.class, SummaryController.class, AuthController.class})
@Import({SecurityConfig.class, CorsConfig.class})
@TestPropertySource(properties = "eip.security.enabled=false")
class ApiSecurityDisabledTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TransactionQueryService transactionQueryService;
    @MockitoBean
    private TransactionCreateService transactionCreateService;
    @MockitoBean
    private com.xpsb.eip.entry.EntryChangeService entryChangeService;
    @MockitoBean
    private com.xpsb.eip.setaside.SetAsideService setAsideService;
    @MockitoBean
    private SummaryService summaryService;

    @Test
    void anonymousRead_is200() throws Exception {
        mvc.perform(get("/api/months"))
                .andExpect(status().isOk());
    }

    @Test
    void anonymousWrite_withoutCsrf_isCreated() throws Exception {
        mvc.perform(post("/api/transactions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-07-01\",\"amount\":10,\"txnType\":\"expense\",\"category\":\"Bills\"}"))
                .andExpect(status().isCreated());
    }

    @Test
    void me_reportsSyntheticOwner() throws Exception {
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.username").value("owner"))
                .andExpect(jsonPath("$.role").value("OWNER"));
    }

    // The dev SPA (localhost:5173) is cross-origin to the API, so every write method must pass the
    // browser's preflight. PUT (Phase 10 budgets) once didn't — MockMvc calls skip the preflight,
    // so only a real browser noticed.
    @Test
    void preflight_fromDevOrigin_allowsEveryWriteMethod() throws Exception {
        for (String method : List.of("POST", "PATCH", "PUT")) {
            mvc.perform(options("/api/budgets")
                            .header("Origin", "http://localhost:5173")
                            .header("Access-Control-Request-Method", method))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Access-Control-Allow-Origin", "http://localhost:5173"))
                    .andExpect(header().string("Access-Control-Allow-Methods", containsString(method)));
        }
    }
}
