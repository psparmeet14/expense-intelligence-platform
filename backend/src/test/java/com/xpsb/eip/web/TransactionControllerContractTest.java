package com.xpsb.eip.web;

import com.xpsb.eip.entry.CreatedTransaction;
import com.xpsb.eip.entry.TransactionCreateService;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.TransactionQueryService;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.service.model.CategoryTransactions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Spec §6 (contract): the drill-down JSON shape, and — the security/clean-arch
 * guard — that internal/audit fields are ABSENT from each item. Plus 400 on
 * missing/blank params and the empty-result 200. Service mocked.
 */
// Servlet filters off: these are HTTP-contract tests; the security chain has its own
// dedicated coverage (ApiSecurityEnabledTest / ApiSecurityDisabledTest).
@AutoConfigureMockMvc(addFilters = false)
@WebMvcTest(TransactionController.class)
class TransactionControllerContractTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private TransactionQueryService transactionQueryService;

    @MockitoBean
    private TransactionCreateService transactionCreateService;

    @MockitoBean
    private com.xpsb.eip.setaside.SetAsideService setAsideService;

    @Test
    void matchesSpecShape() throws Exception {
        when(transactionQueryService.transactionsFor(eq(YearMonth.of(2026, 6)), eq("Eat Out/Order"), any(), any())).thenReturn(
                new CategoryTransactions(new BigDecimal("8312.40"), 21, List.of(
                        new CategoryTransactions.Item(LocalDate.of(2026, 6, 3), new BigDecimal("1037.00"),
                                "expense", null, null,
                                "lunch (30) + chocolate (20) + tea (30) + team dinner (957)", null,
                                List.of(new CategoryTransactions.LineItem("lunch", new BigDecimal("30.00"), null))))));

        mvc.perform(get("/api/transactions").param("month", "2026-06").param("category", "Eat Out/Order"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.month").value("2026-06"))
                .andExpect(jsonPath("$.category").value("Eat Out/Order"))
                .andExpect(jsonPath("$.currency").value("INR"))
                .andExpect(jsonPath("$.total").isNumber())          // raw number, not "₹8,298"
                .andExpect(jsonPath("$.total").value(8312.40))
                .andExpect(jsonPath("$.count").value(21))
                .andExpect(jsonPath("$.items[0].date").value("2026-06-03"))
                .andExpect(jsonPath("$.items[0].amount").isNumber())
                .andExpect(jsonPath("$.items[0].amount").value(1037.00))
                .andExpect(jsonPath("$.items[0].txnType").value("expense"))
                .andExpect(jsonPath("$.items[0].subcategory").value(nullValue()))
                .andExpect(jsonPath("$.items[0].merchant").value(nullValue()))
                .andExpect(jsonPath("$.items[0].description")
                        .value("lunch (30) + chocolate (20) + tea (30) + team dinner (957)"))
                // Phase 5: confirmed line items nest under the row — label/amount/subcategory only
                .andExpect(jsonPath("$.items[0].items[0].label").value("lunch"))
                .andExpect(jsonPath("$.items[0].items[0].amount").value(30.00));
    }

    /**
     * THE allow-list guard: internal/audit columns must never appear in an item.
     * Leaking them couples the API to the storage schema (over-exposure anti-pattern).
     */
    @Test
    void itemExposesOnlyTheSixAllowListedFields_noInternalColumns() throws Exception {
        // All six fields populated so exists() is a meaningful presence check
        // (the null case for subcategory/merchant is covered by matchesSpecShape).
        when(transactionQueryService.transactionsFor(any(), any(), any(), any())).thenReturn(
                new CategoryTransactions(new BigDecimal("1037.00"), 1, List.of(
                        new CategoryTransactions.Item(LocalDate.of(2026, 6, 3), new BigDecimal("1037.00"),
                                "expense", "Dining", "Grill House", "team dinner (957)", "AUTO_CONFIRMED",
                                List.of()))));

        var result = mvc.perform(get("/api/transactions")
                .param("month", "2026-06").param("category", "Eat Out/Order"));

        // the seven allow-listed fields are present (categorizationStatus joined in 2.5)
        for (String field : List.of("date", "amount", "txnType", "subcategory", "merchant", "description",
                "categorizationStatus")) {
            result.andExpect(jsonPath("$.items[0]." + field).exists());
        }
        // every internal/audit field is absent (both snake_case and camelCase spellings)
        for (String forbidden : List.of("txn_id", "txnId", "raw_ref", "rawRef", "dedup_key", "dedupKey",
                "source", "confidence", "created_at", "createdAt", "updated_at", "updatedAt",
                "status", "currency", "category")) {
            result.andExpect(jsonPath("$.items[0]." + forbidden).doesNotExist());
        }
    }

    @Test
    void missingMonthIs400() throws Exception {
        mvc.perform(get("/api/transactions").param("category", "Groceries"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void missingCategoryIs400() throws Exception {
        mvc.perform(get("/api/transactions").param("month", "2026-06"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void blankCategoryIs400() throws Exception {
        // the service rejects blank; the advice must surface it as 400
        when(transactionQueryService.transactionsFor(any(), eq(""), any(), any()))
                .thenThrow(new BadRequestException("category must not be blank"));

        mvc.perform(get("/api/transactions").param("month", "2026-06").param("category", ""))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unknownCategoryIsEmpty200() throws Exception {
        when(transactionQueryService.transactionsFor(any(), any(), any(), any()))
                .thenReturn(new CategoryTransactions(new BigDecimal("0.00"), 0, List.of()));

        mvc.perform(get("/api/transactions").param("month", "2026-06").param("category", "Nonexistent"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(0))
                .andExpect(jsonPath("$.total").value(0))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void forwardsTxnTypeFilterToService() throws Exception {
        // A spend drawer passes txnType=expense so its total matches the donut.
        when(transactionQueryService.transactionsFor(any(), any(), eq("expense"), any()))
                .thenReturn(new CategoryTransactions(new BigDecimal("4266.15"), 6, List.of()));

        mvc.perform(get("/api/transactions")
                        .param("month", "2026-07").param("category", "Bills").param("txnType", "expense"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(4266.15));

        verify(transactionQueryService).transactionsFor(YearMonth.of(2026, 7), "Bills", "expense", null);
    }

    // ---- POST /api/transactions (Phase 3 create) --------------------------

    @Test
    void create_happyPath_is201_withCreatedProjection() throws Exception {
        UUID id = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
        when(transactionCreateService.create(any())).thenReturn(new CreatedTransaction(
                id, 0L, "app", "app:" + id, LocalDate.of(2026, 7, 11), "Transport",
                "Ride-hailing", "Uber", "HUMAN_CONFIRMED", "HUMAN"));

        mvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"date":"2026-07-11","amount":240,"txnType":"expense",
                                 "category":"Transport","subcategory":"Ride-hailing","merchant":"Uber"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.version").value(0))
                .andExpect(jsonPath("$.source").value("app"))
                .andExpect(jsonPath("$.rawRef").value("app:" + id))
                .andExpect(jsonPath("$.categorizationStatus").value("HUMAN_CONFIRMED"))
                .andExpect(jsonPath("$.categorizationSource").value("HUMAN"));
    }

    @Test
    void create_invalidField_is422() throws Exception {
        when(transactionCreateService.create(any()))
                .thenThrow(new UnprocessableException("amount must be greater than 0"));

        mvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"2026-07-11\",\"amount\":0,\"txnType\":\"expense\",\"category\":\"Bills\"}"))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void forwardsStatusFilterToService() throws Exception {
        // the headless review queue: ?status=pending_review
        when(transactionQueryService.transactionsFor(any(), any(), any(), eq("pending_review")))
                .thenReturn(new CategoryTransactions(new BigDecimal("0.00"), 0, List.of()));

        mvc.perform(get("/api/transactions")
                        .param("month", "2026-07").param("category", "Groceries").param("status", "pending_review"))
                .andExpect(status().isOk());

        verify(transactionQueryService).transactionsFor(YearMonth.of(2026, 7), "Groceries", null, "pending_review");
    }

    // ---- Phase 13.3: paid from a set-aside --------------------------------

    @Test
    void create_passesTheSetAsideThrough() throws Exception {
        UUID id = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");
        when(transactionCreateService.create(any())).thenReturn(new CreatedTransaction(
                id, 0L, "app", "app:" + id, LocalDate.of(2026, 7, 11), "Shopping & Salon", null, null,
                "HUMAN_CONFIRMED", "HUMAN"));

        mvc.perform(post("/api/transactions").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"date":"2026-07-11","amount":6000,"txnType":"expense",
                                 "category":"Shopping & Salon","setAsideId":3}
                                """))
                .andExpect(status().isCreated());

        org.mockito.ArgumentCaptor<com.xpsb.eip.entry.CreateTransactionCommand> cmd =
                org.mockito.ArgumentCaptor.forClass(com.xpsb.eip.entry.CreateTransactionCommand.class);
        verify(transactionCreateService).create(cmd.capture());
        org.assertj.core.api.Assertions.assertThat(cmd.getValue().setAsideId()).isEqualTo(3L);
    }

    @Test
    void patchSetAside_movesAnEntry_andNullMovesItBack() throws Exception {
        UUID id = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000003");
        when(setAsideService.assign(id, 3L)).thenReturn(new com.xpsb.eip.setaside.SetAsideService.Assignment(id, 3L, "Phone"));
        when(setAsideService.assign(id, null)).thenReturn(new com.xpsb.eip.setaside.SetAsideService.Assignment(id, null, null));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/transactions/" + id + "/set-aside")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"setAsideId\":3}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.txnId").value(id.toString()))
                .andExpect(jsonPath("$.setAsideId").value(3))
                .andExpect(jsonPath("$.setAsideName").value("Phone"));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch("/api/transactions/" + id + "/set-aside")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"setAsideId\":null}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.setAsideId").isEmpty());
    }
}
