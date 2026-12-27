package com.xpsb.eip.web;

import com.xpsb.eip.entry.EntryChangeService;
import com.xpsb.eip.ledger.PastEntries;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contract (Phase 13.4): the usuals' JSON, and "Nothing since". Services mocked. */
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(EntryController.class)
class EntryControllerContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private PastEntries past;
    @MockitoBean
    private EntryChangeService changes;

    @Test
    void usuals_areWhatOneTapFillsIn() throws Exception {
        when(past.usuals()).thenReturn(List.of(
                new PastEntries.Usual("filter coffee", new BigDecimal("37.00"), "Eat Out/Order", "Cafe/Coffee"),
                new PastEntries.Usual("metro", new BigDecimal("35.00"), "Transport", null)));

        mvc.perform(get("/api/entries/usuals"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].label").value("filter coffee"))
                .andExpect(jsonPath("$[0].amount").value(37.00))
                .andExpect(jsonPath("$[0].category").value("Eat Out/Order"))
                .andExpect(jsonPath("$[0].subcategory").value("Cafe/Coffee"))
                .andExpect(jsonPath("$[1].subcategory").isEmpty());
    }

    @Test
    void caughtUp_needsNoBody() throws Exception {
        mvc.perform(post("/api/entries/caught-up")).andExpect(status().isNoContent());
        verify(changes).caughtUp();
    }
}
