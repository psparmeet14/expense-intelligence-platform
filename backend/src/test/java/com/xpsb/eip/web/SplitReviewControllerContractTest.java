package com.xpsb.eip.web;

import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.repository.projection.ReviewQueueProjection;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.split.ExtractedItem;
import com.xpsb.eip.split.SplitService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Contract (Phase 5): split queue shape + PATCH mapping incl. the zero-balance 422. */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(SplitReviewController.class)
class SplitReviewControllerContractTest {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private SplitService splitService;

    private static ReviewQueueProjection queueRow() {
        ReviewQueueProjection row = mock(ReviewQueueProjection.class);
        when(row.getTxnId()).thenReturn(ID.toString());
        when(row.getVersion()).thenReturn(4L);
        when(row.getTxnDate()).thenReturn(LocalDate.of(2026, 6, 3));
        when(row.getAmount()).thenReturn(new BigDecimal("60.00"));
        when(row.getCategory()).thenReturn("Eat Out/Order");
        when(row.getDescription()).thenReturn("lunch (30) + tea (29)");
        return row;
    }

    @Test
    void suggest_returnsProposedItems() throws Exception {
        when(splitService.suggest("lunch (30) + tea (30)", "Eat Out/Order")).thenReturn(List.of(
                new ExtractedItem("lunch", new BigDecimal("30.00"), "Restaurant"),
                new ExtractedItem("tea", new BigDecimal("30.00"), null)));

        mvc.perform(post("/api/split/suggest").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"description\":\"lunch (30) + tea (30)\",\"category\":\"Eat Out/Order\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].label").value("lunch"))
                .andExpect(jsonPath("$.items[0].amount").value(30.00))
                .andExpect(jsonPath("$.items[0].subcategory").value("Restaurant"))
                .andExpect(jsonPath("$.items[1].subcategory").doesNotExist());
    }

    @Test
    void queue_returnsProposalsWithItemsAndVersion() throws Exception {
        ReviewQueueProjection row = queueRow();   // build BEFORE when() — no nested stubbing
        when(splitService.queue()).thenReturn(List.of(new SplitService.QueueEntry(row,
                List.of(new ExtractedItem("lunch", new BigDecimal("30.00"), "Restaurant"),
                        new ExtractedItem("tea", new BigDecimal("29.00"), null)))));

        mvc.perform(get("/api/splits/queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.items[0].txnId").value(ID.toString()))
                .andExpect(jsonPath("$.items[0].version").value(4))
                .andExpect(jsonPath("$.items[0].amount").value(60.00))
                .andExpect(jsonPath("$.items[0].category").value("Eat Out/Order"))
                .andExpect(jsonPath("$.items[0].proposedItems[0].label").value("lunch"))
                .andExpect(jsonPath("$.items[0].proposedItems[1].amount").value(29.00));
    }

    @Test
    void confirm_mapsThroughToService_andReturnsNewState() throws Exception {
        Transaction updated = transaction("HUMAN_CONFIRMED", 5L);
        when(splitService.review(eq(ID), any())).thenReturn(updated);

        mvc.perform(patch("/api/transactions/" + ID + "/split")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action":"CONFIRM","version":4,
                                 "items":[{"label":"lunch","amount":30.00,"subcategory":"Restaurant"},
                                          {"label":"tea","amount":30.00}]}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.splitStatus").value("HUMAN_CONFIRMED"))
                .andExpect(jsonPath("$.version").value(5));
    }

    @Test
    void offBalanceConfirm_surfacesAs422() throws Exception {
        when(splitService.review(eq(ID), any()))
                .thenThrow(new UnprocessableException("items must sum to the row amount exactly"));

        mvc.perform(patch("/api/transactions/" + ID + "/split")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CONFIRM\",\"version\":4,\"items\":[]}"))
                .andExpect(status().isUnprocessableEntity());
    }

    private static Transaction transaction(String splitStatus, Long version) throws Exception {
        var ctor = Transaction.class.getDeclaredConstructor();
        ctor.setAccessible(true);
        Transaction t = ctor.newInstance();
        set(t, "txnId", ID);
        set(t, "splitStatus", splitStatus);
        set(t, "version", version);
        return t;
    }

    private static void set(Transaction t, String field, Object value) throws Exception {
        Field f = Transaction.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(t, value);
    }
}
