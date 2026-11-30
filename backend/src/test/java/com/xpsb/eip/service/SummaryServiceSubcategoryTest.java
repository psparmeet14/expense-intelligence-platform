package com.xpsb.eip.service;

import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.SubcategoryTotal;
import com.xpsb.eip.service.model.SubcategorySummary;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Phase 2.5 service math: share percentages (HALF_UP, 1dp), ordering (total desc,
 * null bucket last regardless of size), the split-sums-to-total invariant, txnType
 * routing, and the guards (blank category 400; zero-total no divide-by-zero).
 * Repository mocked — the trust-CASE bucketing itself is covered by the IT.
 */
class SummaryServiceSubcategoryTest {

    private static final YearMonth JUL = YearMonth.of(2026, 7);

    private TransactionRepository transactions;
    private SummaryService service;

    @BeforeEach
    void setUp() {
        transactions = mock(TransactionRepository.class);
        service = new SummaryService(transactions, mock(CategoryBudgetRepository.class),
                Clock.systemDefaultZone());
    }

    private static SubcategoryTotal row(String subcategory, String total, long count) {
        return new SubcategoryTotal() {
            @Override public String getSubcategory() { return subcategory; }
            @Override public BigDecimal getTotal() { return new BigDecimal(total); }
            @Override public long getTxnCount() { return count; }
        };
    }

    @Test
    void ordersByTotalDesc_withNullBucketAlwaysLast_andSplitSumsToTotal() {
        // null bucket is the LARGEST — it must still come last
        when(transactions.subcategoryTotalsForMonth("2026-07", "Groceries")).thenReturn(List.of(
                row(null, "500.00", 3),
                row("Meat/Dairy", "300.00", 8),
                row("Supermarket", "200.00", 2)));

        SubcategorySummary summary = service.bySubcategory(JUL, "Groceries", null);

        assertThat(summary.items()).extracting(SubcategorySummary.Item::subcategory)
                .containsExactly("Meat/Dairy", "Supermarket", null);
        assertThat(summary.total()).isEqualByComparingTo("1000.00");
        // invariant: money is re-bucketed, never dropped
        BigDecimal splitSum = summary.items().stream()
                .map(SubcategorySummary.Item::total)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(splitSum).isEqualByComparingTo(summary.total());
    }

    @Test
    void pctOfCategory_isHalfUpToOneDecimal() {
        when(transactions.subcategoryTotalsForMonth("2026-07", "Eat Out/Order")).thenReturn(List.of(
                row("Restaurant", "2.00", 2),
                row("Cafe/Coffee", "1.00", 1)));

        SubcategorySummary summary = service.bySubcategory(JUL, "Eat Out/Order", null);

        assertThat(summary.items().get(0).pctOfCategory()).isEqualByComparingTo("66.7");
        assertThat(summary.items().get(1).pctOfCategory()).isEqualByComparingTo("33.3");
    }

    @Test
    void txnTypeRoutesToTheTypedQuery() {
        when(transactions.subcategoryTotalsForMonth("2026-07", "Investment", "investment"))
                .thenReturn(List.of(row("Mutual Funds/SIP", "23000.00", 1)));

        SubcategorySummary summary = service.bySubcategory(JUL, "Investment", "investment");

        assertThat(summary.items()).hasSize(1);
        verify(transactions).subcategoryTotalsForMonth("2026-07", "Investment", "investment");
        verify(transactions, never()).subcategoryTotalsForMonth(anyString(), anyString());
    }

    @Test
    void emptyMonth_isEmptyResultNotError() {
        when(transactions.subcategoryTotalsForMonth(any(), any())).thenReturn(List.of());

        SubcategorySummary summary = service.bySubcategory(JUL, "Groceries", null);

        assertThat(summary.items()).isEmpty();
        assertThat(summary.total()).isEqualByComparingTo("0.00");
    }

    @Test
    void zeroTotalRows_getPctZero_noDivideByZero() {
        when(transactions.subcategoryTotalsForMonth(any(), any()))
                .thenReturn(List.of(row("Other", "0.00", 1)));

        SubcategorySummary summary = service.bySubcategory(JUL, "Miscellaneous", null);

        assertThat(summary.items().get(0).pctOfCategory()).isEqualByComparingTo("0");
    }

    @Test
    void blankCategory_isBadRequest() {
        assertThatThrownBy(() -> service.bySubcategory(JUL, "  ", null))
                .isInstanceOf(BadRequestException.class);
    }
}
