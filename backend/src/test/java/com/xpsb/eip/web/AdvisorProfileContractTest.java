package com.xpsb.eip.web;

import com.xpsb.eip.advisor.AdvisorService;
import com.xpsb.eip.advisor.AffordabilityVerdict;
import com.xpsb.eip.advisor.Band;
import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.profile.ProfileService;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.UnprocessableException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP-contract tests for the advisor + profile endpoints (filter-free; the security matrix is
 * in ApiSecurityEnabledTest). Verifies the verdict serializes, and the validation/optimistic-lock
 * exceptions map to the right status via ApiExceptionHandler.
 */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(controllers = {AdvisorController.class, ProfileController.class})
class AdvisorProfileContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private AdvisorService advisor;
    @MockitoBean
    private ProfileService profiles;

    @Test
    void check_returnsVerdictJson() throws Exception {
        when(advisor.affordability(any(), any())).thenReturn(verdict(Band.POSTPONE));
        mvc.perform(post("/api/advisor/check").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":60000,\"category\":\"Shopping & Salon\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.band").value("POSTPONE"))
                .andExpect(jsonPath("$.amount").value(60000));
    }

    @Test
    void check_nonPositiveAmount_is400() throws Exception {
        mvc.perform(post("/api/advisor/check").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void getProfile_returnsFields() throws Exception {
        UserProfile p = mock(UserProfile.class);
        when(p.getBirthYear()).thenReturn(1994);
        when(p.getSavingsTargetPct()).thenReturn(BigDecimal.valueOf(20));
        when(p.getCurrency()).thenReturn("INR");
        when(p.getVersion()).thenReturn(3L);
        when(profiles.get()).thenReturn(p);
        mvc.perform(get("/api/profile"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.birthYear").value(1994))
                .andExpect(jsonPath("$.monthlyIncome").doesNotExist())   // Phase 12: salary has its own endpoint
                .andExpect(jsonPath("$.version").value(3));
    }

    @Test
    void patchProfile_staleVersion_is409() throws Exception {
        when(profiles.update(any())).thenThrow(new ConflictException("stale edit"));
        mvc.perform(patch("/api/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":0}"))
                .andExpect(status().isConflict());
    }

    @Test
    void patchProfile_badValue_is422() throws Exception {
        when(profiles.update(any())).thenThrow(new UnprocessableException("liquid savings cannot be negative"));
        mvc.perform(patch("/api/profile").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"liquidSavings\":-5,\"version\":0}"))
                .andExpect(status().isUnprocessableEntity());
    }

    private static AffordabilityVerdict verdict(Band band) {
        BigDecimal z = BigDecimal.ZERO;
        return new AffordabilityVerdict(band, BigDecimal.valueOf(60000), "Shopping & Salon",
                BigDecimal.valueOf(100000), z, z, z, z, z, z, null, null, null, 0, z, false, "note");
    }
}
