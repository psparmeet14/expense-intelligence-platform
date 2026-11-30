package com.xpsb.eip.service;

import com.xpsb.eip.domain.TransactionItem;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.TransactionDetailProjection;
import com.xpsb.eip.service.model.CategoryTransactions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Spec §6 (service): total/count math, mapping to the allow-listed model,
 * month-boundary computation, blank-category rejection, empty result, and (Phase 5)
 * line-item nesting under split parents.
 * Repository mocked — the actual SQL filter is covered by the integration test.
 */
class TransactionQueryServiceTest {

    private static final UUID SPLIT_ID = UUID.fromString("00000000-0000-0000-0000-00000000000a");

    private TransactionRepository transactions;
    private TransactionItemRepository items;
    private TransactionQueryService service;

    @BeforeEach
    void setUp() {
        transactions = mock(TransactionRepository.class);
        items = mock(TransactionItemRepository.class);
        service = new TransactionQueryService(transactions, items);
    }

    private static TransactionDetailProjection row(LocalDate date, String amount, String txnType,
                                                   String subcategory, String merchant, String description) {
        return row(date, amount, txnType, subcategory, merchant, description, UUID.randomUUID(), null);
    }

    private static TransactionDetailProjection row(LocalDate date, String amount, String txnType,
                                                   String subcategory, String merchant, String description,
                                                   UUID txnId, String splitStatus) {
        return new TransactionDetailProjection() {
            @Override public LocalDate getTxnDate() { return date; }
            @Override public BigDecimal getAmount() { return new BigDecimal(amount); }
            @Override public String getTxnType() { return txnType; }
            @Override public String getSubcategory() { return subcategory; }
            @Override public String getMerchant() { return merchant; }
            @Override public String getDescription() { return description; }
            @Override public String getCategorizationStatus() { return "AUTO_CONFIRMED"; }
            @Override public String getTxnId() { return txnId.toString(); }
            @Override public String getSplitStatus() { return splitStatus; }
        };
    }

    @Test
    void computesTotalAndCountAndMapsAllSixFields() {
        when(transactions.findByCategoryInRange(eq("Eat Out/Order"), any(), any())).thenReturn(List.of(
                row(LocalDate.of(2026, 6, 2), "60.00", "expense", null, null, "lunch (30) + tea (30)"),
                row(LocalDate.of(2026, 6, 3), "1037.00", "expense", null, null,
                        "lunch (30) + chocolate (20) + tea (30) + team dinner (957)")));

        CategoryTransactions result = service.transactionsFor(YearMonth.of(2026, 6), "Eat Out/Order");

        assertThat(result.count()).isEqualTo(2);
        assertThat(result.total()).isEqualByComparingTo("1097.00");
        assertThat(result.items()).hasSize(2);

        CategoryTransactions.Item first = result.items().get(0);
        assertThat(first.date()).isEqualTo(LocalDate.of(2026, 6, 2));
        assertThat(first.amount()).isEqualByComparingTo("60.00");
        assertThat(first.txnType()).isEqualTo("expense");
        assertThat(first.subcategory()).isNull();
        assertThat(first.merchant()).isNull();
        assertThat(first.description()).isEqualTo("lunch (30) + tea (30)");
        assertThat(first.lineItems()).isEmpty();          // unsplit rows carry no items
        verify(items, never()).findByTxnIdInAndStatusInOrderByItemIdAsc(anyCollection(), anyCollection());
    }

    @Test
    void splitParent_getsItsConfirmedItemsNested_othersStayEmpty() {
        when(transactions.findByCategoryInRange(eq("Eat Out/Order"), any(), any())).thenReturn(List.of(
                row(LocalDate.of(2026, 6, 2), "60.00", "expense", null, null,
                        "lunch (30) + tea (30)", SPLIT_ID, "AUTO_CONFIRMED"),
                row(LocalDate.of(2026, 6, 3), "199.00", "expense", null, null, "dinner")));
        when(items.findByTxnIdInAndStatusInOrderByItemIdAsc(anyCollection(), anyCollection()))
                .thenReturn(List.of(
                        new TransactionItem(SPLIT_ID, "lunch", new BigDecimal("30.00"), "Restaurant",
                                "LLM", "AUTO_CONFIRMED"),
                        new TransactionItem(SPLIT_ID, "tea", new BigDecimal("30.00"), null,
                                "LLM", "AUTO_CONFIRMED")));

        CategoryTransactions result = service.transactionsFor(YearMonth.of(2026, 6), "Eat Out/Order");

        assertThat(result.items().get(0).lineItems()).containsExactly(
                new CategoryTransactions.LineItem("lunch", new BigDecimal("30.00"), "Restaurant"),
                new CategoryTransactions.LineItem("tea", new BigDecimal("30.00"), null));
        assertThat(result.items().get(1).lineItems()).isEmpty();
        // financial truth untouched: the total is the sum of PARENTS only, never parents+items
        assertThat(result.total()).isEqualByComparingTo("259.00");
    }

    @Test
    void passesHalfOpenMonthBoundariesToRepository() {
        when(transactions.findByCategoryInRange(any(), any(), any())).thenReturn(List.of());

        service.transactionsFor(YearMonth.of(2026, 6), "Groceries");

        verify(transactions).findByCategoryInRange(
                "Groceries", LocalDate.of(2026, 6, 1), LocalDate.of(2026, 7, 1));
    }

    @Test
    void filtersByTxnTypeWhenProvided() {
        when(transactions.findByCategoryAndTypeInRange(eq("Bills"), eq("expense"), any(), any()))
                .thenReturn(List.of(row(LocalDate.of(2026, 7, 3), "199.00", "expense", null, null, "netflix (199)")));

        CategoryTransactions result = service.transactionsFor(YearMonth.of(2026, 7), "Bills", "expense");

        assertThat(result.count()).isEqualTo(1);
        assertThat(result.total()).isEqualByComparingTo("199.00");
        verify(transactions).findByCategoryAndTypeInRange(
                "Bills", "expense", LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 1));
        verify(transactions, never()).findByCategoryInRange(any(), any(), any());
    }

    @Test
    void filtersByStatus_normalizingToUpperCase() {
        when(transactions.findByCategoryAndStatusInRange(eq("Groceries"), eq("PENDING_REVIEW"), any(), any()))
                .thenReturn(List.of(row(LocalDate.of(2026, 7, 4), "426.00", "expense", "Supermarket", "Store", "milk")));

        // API passes the spec-style lowercase ?status=pending_review
        CategoryTransactions result = service.transactionsFor(YearMonth.of(2026, 7), "Groceries", null, "pending_review");

        assertThat(result.count()).isEqualTo(1);
        verify(transactions).findByCategoryAndStatusInRange(
                "Groceries", "PENDING_REVIEW", LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 1));
        verify(transactions, never()).findByCategoryInRange(any(), any(), any());
    }

    @Test
    void filtersByTypeAndStatusWhenBothProvided() {
        when(transactions.findByCategoryAndTypeAndStatusInRange(
                eq("Bills"), eq("expense"), eq("PENDING_REVIEW"), any(), any())).thenReturn(List.of());

        service.transactionsFor(YearMonth.of(2026, 7), "Bills", "expense", "PENDING_REVIEW");

        verify(transactions).findByCategoryAndTypeAndStatusInRange(
                "Bills", "expense", "PENDING_REVIEW", LocalDate.of(2026, 7, 1), LocalDate.of(2026, 8, 1));
    }

    @Test
    void unknownCategoryYieldsEmptyResultNotError() {
        when(transactions.findByCategoryInRange(any(), any(), any())).thenReturn(List.of());

        CategoryTransactions result = service.transactionsFor(YearMonth.of(2026, 6), "Nonexistent");

        assertThat(result.count()).isZero();
        assertThat(result.total()).isEqualByComparingTo("0.00");
        assertThat(result.items()).isEmpty();
    }

    @Test
    void blankOrEmptyCategoryIsRejectedAsBadRequest() {
        assertThatThrownBy(() -> service.transactionsFor(YearMonth.of(2026, 6), "   "))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.transactionsFor(YearMonth.of(2026, 6), ""))
                .isInstanceOf(BadRequestException.class);
    }
}
