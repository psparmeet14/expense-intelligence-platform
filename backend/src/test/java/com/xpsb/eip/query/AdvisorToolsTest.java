package com.xpsb.eip.query;

import com.xpsb.eip.advisor.AdvisorService;
import com.xpsb.eip.advisor.AffordabilityVerdict;
import com.xpsb.eip.advisor.Band;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Ask's affordability tool (Phase 13.3) hands back the very verdict the afford check computes —
 * the model narrates it but never works it out. Invented figures.
 */
class AdvisorToolsTest {

    private final AdvisorService advisor = mock(AdvisorService.class);
    private final AdvisorTools tools = new AdvisorTools(advisor);

    private static final AffordabilityVerdict VERDICT = new AffordabilityVerdict(Band.COMFORTABLE,
            BigDecimal.valueOf(55000), "Shopping & Salon", null, null, null, null, null, null, null, null, null, null,
            null, BigDecimal.valueOf(55000), BigDecimal.ZERO, true, null, null, null, null, 0, BigDecimal.ZERO, false, "note");

    @Test
    void aNamedSetAside_isLookedUp_andTheVerdictComesBackAsIs() {
        when(advisor.setAsideIdNamed("Phone")).thenReturn(3L);
        when(advisor.affordability(BigDecimal.valueOf(55000.0), "Shopping & Salon", 3L)).thenReturn(VERDICT);

        assertThat(tools.checkAffordability(55000, "Shopping & Salon", "Phone")).isSameAs(VERDICT);
        assertThat(tools.invocations()).singleElement()
                .satisfies(i -> assertThat(i.params()).containsEntry("setAside", "Phone"));
    }

    @Test
    void withoutASetAside_noneIsLookedUp() {
        when(advisor.affordability(BigDecimal.valueOf(8000.0), null, null)).thenReturn(VERDICT);

        assertThat(tools.checkAffordability(8000, " ", null)).isSameAs(VERDICT);
        verify(advisor, never()).setAsideIdNamed(any());
    }
}
