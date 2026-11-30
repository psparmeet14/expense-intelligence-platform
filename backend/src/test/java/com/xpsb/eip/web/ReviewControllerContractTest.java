package com.xpsb.eip.web;

import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.repository.projection.ReviewQueueProjection;
import com.xpsb.eip.review.ReviewService;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.UnprocessableException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Review-flow HTTP contract (Task 3): the status-code mapping the spec pins —
 * 200 confirm/reject, 400 category change, 404 unknown row, 409 stale/state conflict,
 * 422 taxonomy violation — plus the queue and taxonomy read shapes. Service mocked.
 */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(ReviewController.class)
class ReviewControllerContractTest {

    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private ReviewService reviewService;

    private static Transaction confirmedRow() {
        try {
            var ctor = Transaction.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            Transaction row = ctor.newInstance();
            ReflectionTestUtils.setField(row, "txnId", ID);
            ReflectionTestUtils.setField(row, "category", "Bills");
            ReflectionTestUtils.setField(row, "version", 4L);
            row.setMerchant("Netflix");
            row.setSubcategory("Subscriptions");
            row.setCategorizationStatus("HUMAN_CONFIRMED");
            row.setCategorizationSource("HUMAN");
            row.setCategorizationConfidence(BigDecimal.ONE);
            return row;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    @Test
    void confirmHappyPath_is200_withUpdatedSliceAndNewVersion() throws Exception {
        when(reviewService.review(eq(ID), any())).thenReturn(confirmedRow());

        mvc.perform(patch("/api/transactions/" + ID + "/categorization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action":"CONFIRM","version":3,"merchant":"Netflix","subcategory":"Subscriptions"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ID.toString()))
                .andExpect(jsonPath("$.version").value(4))
                .andExpect(jsonPath("$.category").value("Bills"))
                .andExpect(jsonPath("$.merchant").value("Netflix"))
                .andExpect(jsonPath("$.subcategory").value("Subscriptions"))
                .andExpect(jsonPath("$.categorizationStatus").value("HUMAN_CONFIRMED"))
                .andExpect(jsonPath("$.categorizationSource").value("HUMAN"));
    }

    @Test
    void categoryChangeAttempt_is400() throws Exception {
        when(reviewService.review(eq(ID), any()))
                .thenThrow(new BadRequestException("category is immutable through review"));

        mvc.perform(patch("/api/transactions/" + ID + "/categorization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"action":"CONFIRM","version":0,"category":"Groceries","subcategory":"Other"}
                                """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownRow_is404() throws Exception {
        when(reviewService.review(eq(ID), any())).thenThrow(new NotFoundException("no transaction"));

        mvc.perform(patch("/api/transactions/" + ID + "/categorization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CONFIRM\",\"version\":0}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void staleVersionOrNonPendingState_is409() throws Exception {
        when(reviewService.review(eq(ID), any())).thenThrow(new ConflictException("stale edit"));

        mvc.perform(patch("/api/transactions/" + ID + "/categorization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CONFIRM\",\"version\":1}"))
                .andExpect(status().isConflict());
    }

    @Test
    void optimisticLockRaceAtFlush_is409() throws Exception {
        when(reviewService.review(eq(ID), any()))
                .thenThrow(new ObjectOptimisticLockingFailureException(Transaction.class, ID));

        mvc.perform(patch("/api/transactions/" + ID + "/categorization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CONFIRM\",\"version\":0}"))
                .andExpect(status().isConflict());
    }

    @Test
    void invalidSubcategory_is422() throws Exception {
        when(reviewService.review(eq(ID), any()))
                .thenThrow(new UnprocessableException("subcategory 'Fuel' is not valid for category 'Bills'"));

        mvc.perform(patch("/api/transactions/" + ID + "/categorization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CONFIRM\",\"version\":0,\"subcategory\":\"Fuel\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void malformedId_is400() throws Exception {
        mvc.perform(patch("/api/transactions/not-a-uuid/categorization")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"action\":\"CONFIRM\",\"version\":0}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void queue_exposesIdAndVersion_forTheWritePath() throws Exception {
        ReviewQueueProjection row = new ReviewQueueProjection() {
            @Override public String getTxnId() { return ID.toString(); }
            @Override public Long getVersion() { return 2L; }
            @Override public LocalDate getTxnDate() { return LocalDate.of(2025, 3, 1); }
            @Override public BigDecimal getAmount() { return new BigDecimal("100.00"); }
            @Override public String getDescription() { return "beard (100)"; }
            @Override public String getCategory() { return "Shopping & Salon"; }
            @Override public String getMerchant() { return null; }
            @Override public String getSubcategory() { return "Personal Care/Salon"; }
            @Override public BigDecimal getConfidence() { return new BigDecimal("0.60"); }
        };
        when(reviewService.queue()).thenReturn(List.of(row));

        mvc.perform(get("/api/review/queue"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(1))
                .andExpect(jsonPath("$.items[0].id").value(ID.toString()))
                .andExpect(jsonPath("$.items[0].version").value(2))
                .andExpect(jsonPath("$.items[0].category").value("Shopping & Salon"))
                .andExpect(jsonPath("$.items[0].subcategory").value("Personal Care/Salon"));
    }

    @Test
    void taxonomy_returnsCategoryToChildrenMap() throws Exception {
        when(reviewService.taxonomy()).thenReturn(Map.of(
                "Rent", List.of(),
                "Bills", List.of("Insurance", "Other", "Subscriptions")));

        mvc.perform(get("/api/taxonomy"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.Bills[0]").value("Insurance"))
                .andExpect(jsonPath("$.Rent").isEmpty());
    }
}
