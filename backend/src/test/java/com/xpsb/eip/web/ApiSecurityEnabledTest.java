package com.xpsb.eip.web;

import com.xpsb.eip.entry.TransactionCreateService;
import com.xpsb.eip.review.ReviewService;
import com.xpsb.eip.security.SecurityConfig;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TransactionQueryService;
import com.xpsb.eip.split.SplitService;
import com.xpsb.eip.suggest.SuggestService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.formLogin;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestBuilders.logout;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The Phase 6 security matrix with the toggle ON: authentication required, owner/demo
 * role split on the three mutating endpoints, CSRF enforcement, JSON login/logout, and
 * the query rate limit. Controller collaborators are mocked — these tests assert the
 * FILTER CHAIN's decisions (status codes), not controller behavior (the contract tests
 * own that, filter-free).
 *
 * <p>{@code NlQueryService} is deliberately NOT mocked: demo → {@code POST /api/query}
 * expecting 503 proves authorization passed and the request reached the controller's
 * empty-provider path (same scenario {@code NlQueryControllerUnavailableTest} pins).
 */
@WebMvcTest(controllers = {TransactionController.class, SummaryController.class, ReviewController.class,
        SuggestController.class, SplitReviewController.class, NlQueryController.class, AuthController.class,
        AdvisorController.class, ProfileController.class, BudgetController.class, LedgerController.class,
        SalaryController.class, SetAsideController.class, PlanController.class, EntryController.class,
        CheckInController.class})
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "eip.security.enabled=true",
        "eip.security.owner.username=owner",
        "eip.security.owner.password={noop}ownerpw",
        "eip.security.demo.username=demo",
        "eip.security.demo.password={noop}demopw",
        "eip.security.query-rate-limit.limit=10",
        "eip.security.query-rate-limit.window=60s"})
class ApiSecurityEnabledTest {

    private static final String CREATE_BODY = """
            {"date":"2026-07-01","amount":10,"txnType":"expense","category":"Bills"}""";

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TransactionQueryService transactionQueryService;
    @MockitoBean
    private TransactionCreateService transactionCreateService;
    @MockitoBean
    private com.xpsb.eip.entry.EntryChangeService entryChangeService;
    @MockitoBean
    private SummaryService summaryService;
    @MockitoBean
    private ReviewService reviewService;
    @MockitoBean
    private SuggestService suggestService;
    @MockitoBean
    private SplitService splitService;
    @MockitoBean
    private com.xpsb.eip.advisor.AdvisorService advisorService;
    @MockitoBean
    private com.xpsb.eip.profile.ProfileService profileService;
    @MockitoBean
    private com.xpsb.eip.budget.BudgetService budgetService;
    @MockitoBean
    private com.xpsb.eip.ledger.LedgerService ledgerService;
    @MockitoBean
    private com.xpsb.eip.salary.SalaryService salaryService;
    @MockitoBean
    private com.xpsb.eip.salary.SalaryMonthService salaryMonthService;
    @MockitoBean
    private com.xpsb.eip.setaside.SetAsideService setAsideService;
    @MockitoBean
    private com.xpsb.eip.plan.FlexibleMoneyService flexibleMoneyService;
    @MockitoBean
    private com.xpsb.eip.ledger.PastEntries pastEntries;
    @MockitoBean
    private com.xpsb.eip.checkin.CheckInService checkInService;
    @MockitoBean
    private com.xpsb.eip.checkin.WrapUpService wrapUpService;

    // --- authentication ---------------------------------------------------------

    @Test
    void anonymousRead_is401ProblemDetail() throws Exception {
        mvc.perform(get("/api/months"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.detail").value("authentication required"));
    }

    @Test
    void authenticatedDemo_canRead() throws Exception {
        mvc.perform(get("/api/months").with(user("demo").roles("DEMO")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/review/groups").with(user("demo").roles("DEMO")))
                .andExpect(status().isOk());
    }

    // --- role split on the mutating endpoints ------------------------------------

    @Test
    void demoWrites_are403() throws Exception {
        mvc.perform(post("/api/transactions").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("insufficient permissions"));
        for (String path : new String[] {"/api/review/choose", "/api/review/accept"}) {
            mvc.perform(post(path).with(user("demo").roles("DEMO")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"entries\":[]}"))
                    .andExpect(status().isForbidden());
        }
        org.mockito.Mockito.verifyNoInteractions(reviewService);
        mvc.perform(patch("/api/transactions/00000000-0000-0000-0000-000000000001/split")
                        .with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerWrite_withCsrf_isCreated() throws Exception {
        mvc.perform(post("/api/transactions").with(user("owner").roles("OWNER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE_BODY))
                .andExpect(status().isCreated());
    }

    // --- CSRF --------------------------------------------------------------------

    @Test
    void ownerWrite_withoutCsrf_is403() throws Exception {
        mvc.perform(post("/api/transactions").with(user("owner").roles("OWNER"))
                        .contentType(MediaType.APPLICATION_JSON).content(CREATE_BODY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("invalid or missing CSRF token"));
    }

    // --- read-only POSTs stay open to the demo role -------------------------------

    @Test
    void demoQuery_passesAuthorization_reachesEmptyProvider503() throws Exception {
        mvc.perform(post("/api/query").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"total in june?\"}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void demoSuggestEndpoints_are200() throws Exception {
        mvc.perform(post("/api/categorization/suggest").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"cab\",\"amount\":100,\"date\":\"2026-07-01\"}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/split/suggest").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"tea (30) + snack (20)\",\"amount\":50}"))
                .andExpect(status().isOk());
    }

    // --- advisor (Phase 7): reads demo-allowed, profile edit owner-only ------------

    @Test
    void demoCanCallAdvisorCheck() throws Exception {
        when(advisorService.affordability(any(), any(), any())).thenReturn(comfortableVerdict());
        mvc.perform(post("/api/advisor/check").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":10000,\"category\":\"Shopping & Salon\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.band").value("COMFORTABLE"));
    }

    @Test
    void demoCanReadProfile() throws Exception {
        com.xpsb.eip.domain.UserProfile p = stubProfile();
        when(profileService.get()).thenReturn(p);
        mvc.perform(get("/api/profile").with(user("demo").roles("DEMO")))
                .andExpect(status().isOk());
    }

    @Test
    void demoProfileEdit_is403() throws Exception {
        mvc.perform(patch("/api/profile").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("insufficient permissions"));
    }

    @Test
    void ownerProfileEdit_withoutCsrf_is403() throws Exception {
        mvc.perform(patch("/api/profile").with(user("owner").roles("OWNER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerProfileEdit_withCsrf_is200() throws Exception {
        com.xpsb.eip.domain.UserProfile p = stubProfile();
        when(profileService.update(any())).thenReturn(p);
        mvc.perform(patch("/api/profile").with(user("owner").roles("OWNER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"savingsTargetPct\":20,\"version\":0}"))
                .andExpect(status().isOk());
    }

    private static com.xpsb.eip.advisor.AffordabilityVerdict comfortableVerdict() {
        java.math.BigDecimal z = java.math.BigDecimal.ZERO;
        return new com.xpsb.eip.advisor.AffordabilityVerdict(
                com.xpsb.eip.advisor.Band.COMFORTABLE, java.math.BigDecimal.valueOf(10000), "Shopping & Salon",
                java.math.BigDecimal.valueOf(100000), z, z, z, z, java.util.List.of(), z, z, 17, z, null, z,
                java.math.BigDecimal.valueOf(10000), false, null, null, null, null, 0, z, false, "ok");
    }

    private static com.xpsb.eip.domain.UserProfile stubProfile() {
        com.xpsb.eip.domain.UserProfile p = org.mockito.Mockito.mock(com.xpsb.eip.domain.UserProfile.class);
        when(p.getSavingsTargetPct()).thenReturn(java.math.BigDecimal.valueOf(20));
        when(p.getCurrency()).thenReturn("INR");
        when(p.getVersion()).thenReturn(0L);
        return p;
    }

    // --- Phase 10 budget settings: demo reads, only the owner writes ---------------

    private static final String BUDGET_BODY = "{\"budgets\":[{\"category\":\"Bills\",\"budget\":5000}]}";

    private void stubBudgets() {
        com.xpsb.eip.budget.BudgetService.Settings settings = new com.xpsb.eip.budget.BudgetService.Settings(
                java.time.YearMonth.of(2026, 12), java.util.List.of(), true);
        when(budgetService.current()).thenReturn(settings);
        when(budgetService.update(any(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(settings);
    }

    @Test
    void demoCanReadBudgets() throws Exception {
        stubBudgets();
        mvc.perform(get("/api/budgets").with(user("demo").roles("DEMO")))
                .andExpect(status().isOk());
    }

    @Test
    void demoBudgetEdit_is403() throws Exception {
        mvc.perform(put("/api/budgets").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(BUDGET_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerBudgetEdit_withoutCsrf_is403() throws Exception {
        mvc.perform(put("/api/budgets").with(user("owner").roles("OWNER"))
                        .contentType(MediaType.APPLICATION_JSON).content(BUDGET_BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerBudgetEdit_withCsrf_is200() throws Exception {
        stubBudgets();
        mvc.perform(put("/api/budgets").with(user("owner").roles("OWNER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(BUDGET_BODY))
                .andExpect(status().isOk());
    }

    // --- Phase 11 ledger: read-only, so the demo can use it ------------------------

    @Test
    void demoCanReadLedger_anonymousCannot() throws Exception {
        when(ledgerService.page(any())).thenReturn(new com.xpsb.eip.ledger.LedgerService.Page(0, 50, false, 0,
                java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO, java.util.Map.of(), java.util.List.of()));
        mvc.perform(get("/api/ledger").with(user("demo").roles("DEMO")))
                .andExpect(status().isOk());
        mvc.perform(get("/api/ledger"))
                .andExpect(status().isUnauthorized());
    }

    // --- Phase 12 salary: demo reads the (synthetic) figures, only the owner sets it --

    @Test
    void demoCanReadSalary_butCannotSetIt() throws Exception {
        when(salaryService.current()).thenReturn(new com.xpsb.eip.salary.SalaryService.Setting(
                java.time.YearMonth.of(2026, 12), null, null));
        mvc.perform(get("/api/salary").with(user("demo").roles("DEMO")))
                .andExpect(status().isOk());
        mvc.perform(put("/api/salary").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"salary\":100000}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void ownerSetsSalary_onlyWithCsrf() throws Exception {
        when(salaryService.set(any(), org.mockito.ArgumentMatchers.anyBoolean())).thenReturn(
                new com.xpsb.eip.salary.SalaryService.Setting(java.time.YearMonth.of(2026, 12), java.math.BigDecimal.TEN, null));
        mvc.perform(put("/api/salary").with(user("owner").roles("OWNER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"salary\":100000}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/salary").with(user("owner").roles("OWNER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"salary\":100000}"))
                .andExpect(status().isOk());
    }

    // --- Phase 13.3 set-asides: demo reads the list, only the owner changes it -------

    private static final String SET_ASIDE_BODY = "{\"name\":\"Phone\",\"monthlyAmount\":4000}";

    @Test
    void demoCanReadSetAsides_butEveryWriteIs403() throws Exception {
        when(setAsideService.overview()).thenReturn(new com.xpsb.eip.setaside.SetAsideService.Overview(
                java.time.YearMonth.of(2026, 12), java.util.List.of(), java.math.BigDecimal.ZERO, null));
        mvc.perform(get("/api/set-asides").with(user("demo").roles("DEMO")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/set-asides").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(SET_ASIDE_BODY))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/set-asides/1").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(SET_ASIDE_BODY))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/set-asides/1/close").with(user("demo").roles("DEMO")).with(csrf()))
                .andExpect(status().isForbidden());
    }

    // --- Phase 13.4: fixing entries and "Nothing since" are the owner's; reading isn't --

    private static final String ENTRY = "/api/transactions/aaaaaaaa-0000-0000-0000-000000000001";

    private static java.util.List<org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder> entryWrites() {
        return java.util.List.of(put(ENTRY), post(ENTRY + "/delete"), patch(ENTRY + "/subcategory"), post("/api/entries/caught-up"));
    }

    @Test
    void demoCanReadAnEntryAndTheUsuals_butEveryChangeIs403() throws Exception {
        mvc.perform(get(ENTRY).with(user("demo").roles("DEMO"))).andExpect(status().isOk());
        mvc.perform(get("/api/entries/usuals").with(user("demo").roles("DEMO"))).andExpect(status().isOk());

        for (var write : entryWrites()) {
            mvc.perform(write.with(user("demo").roles("DEMO")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.detail").value("insufficient permissions"));
        }
        org.mockito.Mockito.verify(entryChangeService, org.mockito.Mockito.never()).caughtUp();
    }

    @Test
    void ownerCanChangeEntries_onlyWithCsrf() throws Exception {
        for (var write : entryWrites()) {
            mvc.perform(write.with(user("owner").roles("OWNER"))
                            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                    .andExpect(status().isForbidden());
        }
        for (var write : entryWrites()) {
            mvc.perform(write.with(user("owner").roles("OWNER")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"version\":0}"))
                    .andExpect(status().is2xxSuccessful());
        }
    }

    @Test
    void demoCanReadTheCheckInAndTheWrapUp_butOnlyTheOwnerMarksOneDone() throws Exception {
        String body = "{\"kind\":\"week\",\"start\":\"2026-12-14\"}";
        mvc.perform(get("/api/check-in").with(user("demo").roles("DEMO"))).andExpect(status().isOk());
        mvc.perform(get("/api/wrap-up?month=2026-11").with(user("demo").roles("DEMO"))).andExpect(status().isOk());
        mvc.perform(post("/api/check-in/done").with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/check-in/done").with(user("owner").roles("OWNER"))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());          // no CSRF token
        org.mockito.Mockito.verify(checkInService, org.mockito.Mockito.never()).done(any(), any());

        mvc.perform(post("/api/check-in/done").with(user("owner").roles("OWNER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isNoContent());
        org.mockito.Mockito.verify(checkInService).done("week", java.time.LocalDate.of(2026, 12, 14));
    }

    @Test
    void demoCannotMoveAnEntryOntoASetAside() throws Exception {
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .patch("/api/transactions/aaaaaaaa-0000-0000-0000-000000000001/set-aside")
                        .with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"setAsideId\":1}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void demoCanReadThePlan() throws Exception {
        when(flexibleMoneyService.plan()).thenReturn(new com.xpsb.eip.plan.FlexibleMoneyService.PlanSummary(
                java.time.YearMonth.of(2026, 12), null, false, java.math.BigDecimal.ZERO, java.math.BigDecimal.ZERO,
                null, null, java.math.BigDecimal.ZERO, null, null, java.math.BigDecimal.ZERO, null));
        mvc.perform(get("/api/plan").with(user("demo").roles("DEMO")))
                .andExpect(status().isOk());
    }

    @Test
    void ownerCreatesSetAsides_onlyWithCsrf() throws Exception {
        when(setAsideService.create(any())).thenReturn(new com.xpsb.eip.setaside.SetAsideService.Overview(
                java.time.YearMonth.of(2026, 12), java.util.List.of(), java.math.BigDecimal.ZERO, null));
        mvc.perform(post("/api/set-asides").with(user("owner").roles("OWNER"))
                        .contentType(MediaType.APPLICATION_JSON).content(SET_ASIDE_BODY))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/set-asides").with(user("owner").roles("OWNER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(SET_ASIDE_BODY))
                .andExpect(status().isCreated());
    }

    // --- login / logout / me -------------------------------------------------------

    @Test
    void login_success_returnsIdentityJson() throws Exception {
        mvc.perform(formLogin("/api/auth/login").user("owner").password("ownerpw"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.username").value("owner"))
                .andExpect(jsonPath("$.role").value("OWNER"));
    }

    @Test
    void login_badPassword_is401ProblemDetail() throws Exception {
        mvc.perform(formLogin("/api/auth/login").user("owner").password("wrong"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("invalid username or password"));
    }

    @Test
    void logout_is204() throws Exception {
        mvc.perform(logout("/api/auth/logout"))
                .andExpect(status().isNoContent());
    }

    @Test
    void me_anonymous_is200Unauthenticated() throws Exception {
        mvc.perform(get("/api/auth/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(false))
                .andExpect(jsonPath("$.demoLogin").value(false));
    }

    // Phase 9: with demo-login off (the default) the one-click path doesn't exist — 404, not
    // a 401 that would advertise it. ApiSecurityDemoLoginTest covers it switched on.
    @Test
    void demoLogin_whenDisabled_is404() throws Exception {
        mvc.perform(post("/api/auth/demo").with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void me_demo_reportsRole() throws Exception {
        mvc.perform(get("/api/auth/me").with(user("demo").roles("DEMO")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.authenticated").value(true))
                .andExpect(jsonPath("$.role").value("DEMO"));
    }

    // --- rate limit through the whole chain ----------------------------------------

    @Test
    void eleventhQueryInWindow_sameSession_is429() throws Exception {
        MockHttpSession session = new MockHttpSession();
        for (int i = 1; i <= 10; i++) {
            mvc.perform(post("/api/query").session(session)
                            .with(user("demo").roles("DEMO")).with(csrf())
                            .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q?\"}"))
                    .andExpect(status().isServiceUnavailable());
        }
        mvc.perform(post("/api/query").session(session)
                        .with(user("demo").roles("DEMO")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"q?\"}"))
                .andExpect(status().isTooManyRequests())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON));
    }
}
