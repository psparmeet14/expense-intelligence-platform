package com.xpsb.eip.web;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Booted without the live profile → no {@code NlQueryService} bean → the {@code ObjectProvider}
 * is empty and the endpoint 503s honestly (rather than 500ing). No {@code @MockitoBean} here on
 * purpose: that absence IS the scenario under test.
 */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(NlQueryController.class)
class NlQueryControllerUnavailableTest {

    @Autowired
    private MockMvc mvc;

    @Test
    void whenQueryServiceAbsent_is503() throws Exception {
        mvc.perform(post("/api/query").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"groceries in may 2026?\"}"))
                .andExpect(status().isServiceUnavailable());
    }
}
