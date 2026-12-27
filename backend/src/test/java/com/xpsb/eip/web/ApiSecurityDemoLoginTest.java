package com.xpsb.eip.web;

import com.xpsb.eip.entry.TransactionCreateService;
import com.xpsb.eip.security.SecurityConfig;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TransactionQueryService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Phase 9 "Try the demo" with {@code eip.security.demo-login=true}: one POST, no password,
 * yields a real demo session — which can read, can't write, and was issued with the same
 * session-fixation protection as a password login. The toggle-off 404 lives in
 * {@link ApiSecurityEnabledTest}.
 */
@WebMvcTest(controllers = {AuthController.class, SummaryController.class, TransactionController.class})
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "eip.security.enabled=true",
        "eip.security.owner.username=owner",
        "eip.security.owner.password={noop}ownerpw",
        "eip.security.demo.username=demo",
        "eip.security.demo.password={noop}demopw",
        "eip.security.query-rate-limit.limit=10",
        "eip.security.query-rate-limit.window=60s",
        "eip.security.demo-login=true"})
class ApiSecurityDemoLoginTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SummaryService summaryService;
    @MockitoBean
    private TransactionQueryService transactionQueryService;
    @MockitoBean
    private TransactionCreateService transactionCreateService;
    @MockitoBean
    private com.xpsb.eip.entry.EntryChangeService entryChangeService;
    @MockitoBean
    private com.xpsb.eip.setaside.SetAsideService setAsideService;

    @Test
    void me_anonymous_advertisesDemoLogin() throws Exception {
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andExpect(jsonPath("$.demoLogin").value(true));
    }

    @Test
    void demoLogin_withoutCsrf_is403() throws Exception {
        mvc.perform(post("/api/auth/demo"))
                .andExpect(status().isForbidden());
    }

    @Test
    void demoLogin_returnsDemoIdentity_andRotatesSessionId() throws Exception {
        MockHttpSession before = new MockHttpSession();
        String idBefore = before.getId();

        MvcResult result = mvc.perform(post("/api/auth/demo").session(before).with(csrf()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.username").value("demo"))
                .andExpect(jsonPath("$.role").value("DEMO"))
                .andReturn();

        assertThat(result.getRequest().getSession(false).getId()).isNotEqualTo(idBefore);
    }

    @Test
    void demoSession_canRead_butCannotWrite() throws Exception {
        MockHttpSession session = (MockHttpSession) mvc.perform(post("/api/auth/demo").with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getRequest().getSession(false);

        mvc.perform(get("/api/months").session(session))
                .andExpect(status().isOk());
        mvc.perform(post("/api/transactions").session(session).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-07-01\",\"amount\":10,\"txnType\":\"expense\",\"category\":\"Bills\"}"))
                .andExpect(status().isForbidden());
    }
}
