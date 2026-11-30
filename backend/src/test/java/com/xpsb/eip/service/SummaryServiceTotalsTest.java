package com.xpsb.eip.service;

import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryTotal;
import com.xpsb.eip.service.model.CategoryTotals;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * sum_categories math + validation (Phase 4.1). The grand total is computed here (BigDecimal),
 * never by the caller — that's the whole point of the endpoint. Investment/unknown → 422;
 * an empty range is a valid 0.00, not an error.
 */
class SummaryServiceTotalsTest {

    private final TransactionRepository repo = mock(TransactionRepository.class);
    private final SummaryService service = new SummaryService(repo, mock(CategoryBudgetRepository.class));

    private static CategoryTotal ct(String category, String total) {
        return new CategoryTotal() {
            public String getCategory() { return category; }
            public BigDecimal getTotal() { return new BigDecimal(total); }
            public long getTxnCount() { return 0; }
        };
    }

    private CategoryTotals.Line line(CategoryTotals r, String category) {
        return r.breakdown().stream().filter(l -> l.category().equals(category)).findFirst().orElseThrow();
    }

    @Test
    void singleMonth_breakdownAndGrandTotal_computedInService() {
        when(repo.expenseTotalsForCategoriesInRange(eq(List.of("Groceries", "Transport")), eq("2026-05"), eq("2026-05")))
                .thenReturn(List.of(ct("Groceries", "3450.00"), ct("Transport", "9800.00")));

        CategoryTotals r = service.categoryTotals(List.of("Groceries", "Transport"),
                YearMonth.of(2026, 5), YearMonth.of(2026, 5), true);

        assertThat(r.scope().month()).isEqualTo("2026-05");
        assertThat(r.scope().from()).isNull();
        assertThat(r.txnType()).isEqualTo("expense");
        assertThat(line(r, "Groceries").total()).isEqualByComparingTo("3450.00");
        assertThat(line(r, "Transport").total()).isEqualByComparingTo("9800.00");
        assertThat(r.grandTotal()).isEqualByComparingTo("13250.00");   // 3450 + 9800, in Java not the model
    }

    @Test
    void rangeForm_scopeCarriesFromTo() {
        when(repo.expenseTotalsForCategoriesInRange(any(), anyString(), anyString()))
                .thenReturn(List.of(ct("Groceries", "40000.00")));

        CategoryTotals r = service.categoryTotals(List.of("Groceries"),
                YearMonth.of(2025, 7), YearMonth.of(2026, 6), false);

        assertThat(r.scope().month()).isNull();
        assertThat(r.scope().from()).isEqualTo("2025-07");
        assertThat(r.scope().to()).isEqualTo("2026-06");
        assertThat(r.grandTotal()).isEqualByComparingTo("40000.00");
    }

    @Test
    void goldenNumber_paiseExact() {
        when(repo.expenseTotalsForCategoriesInRange(any(), anyString(), anyString()))
                .thenReturn(List.of(ct("Groceries", "100.50"), ct("Bills", "200.25")));

        CategoryTotals r = service.categoryTotals(List.of("Groceries", "Bills"),
                YearMonth.of(2026, 5), YearMonth.of(2026, 5), true);
        assertThat(r.grandTotal()).isEqualByComparingTo("300.75");
    }

    @Test
    void categoryAbsentInRange_isZero_notMissing() {
        when(repo.expenseTotalsForCategoriesInRange(any(), anyString(), anyString()))
                .thenReturn(List.of(ct("Groceries", "500.00")));   // Transport absent

        CategoryTotals r = service.categoryTotals(List.of("Groceries", "Transport"),
                YearMonth.of(2026, 5), YearMonth.of(2026, 5), true);
        assertThat(line(r, "Transport").total()).isEqualByComparingTo("0.00");
        assertThat(r.grandTotal()).isEqualByComparingTo("500.00");
    }

    @Test
    void emptyResult_isZero_notError() {
        when(repo.expenseTotalsForCategoriesInRange(any(), anyString(), anyString())).thenReturn(List.of());

        CategoryTotals r = service.categoryTotals(List.of("Groceries"),
                YearMonth.of(2019, 1), YearMonth.of(2019, 1), true);
        assertThat(r.grandTotal()).isEqualByComparingTo("0.00");
    }

    @Test
    void investment_is422_trackedSeparately() {
        assertThatThrownBy(() -> service.categoryTotals(List.of("Groceries", "Investment"),
                YearMonth.of(2026, 5), YearMonth.of(2026, 5), true))
                .isInstanceOf(UnprocessableException.class)
                .hasMessageContaining("separately");
    }

    @Test
    void unknownCategory_is422_named() {
        assertThatThrownBy(() -> service.categoryTotals(List.of("Nonsense"),
                YearMonth.of(2026, 5), YearMonth.of(2026, 5), true))
                .isInstanceOf(UnprocessableException.class)
                .hasMessageContaining("Nonsense");
    }

    @Test
    void noCategories_is400() {
        assertThatThrownBy(() -> service.categoryTotals(List.of(),
                YearMonth.of(2026, 5), YearMonth.of(2026, 5), true))
                .isInstanceOf(BadRequestException.class);
    }
}
