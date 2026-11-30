package com.xpsb.eip.service;

import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryTotal;
import com.xpsb.eip.repository.projection.MonthFlowTotal;
import com.xpsb.eip.service.model.CategorySummary;
import com.xpsb.eip.service.model.TrendPoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Spec §6 for views 2 and 3: pctOfTotal math (incl. the totalSpent=0 divide
 * guard) and the trend month/flow pivot. Pure unit tests — no DB.
 */
class SummaryServiceViewsTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 5);

    private TransactionRepository transactions;
    private SummaryService service;

    @BeforeEach
    void setUp() {
        transactions = mock(TransactionRepository.class);
        service = new SummaryService(transactions, mock(CategoryBudgetRepository.class));
    }

    private static CategoryTotal total(String category, String amount, long txnCount) {
        return new CategoryTotal() {
            @Override public String getCategory() { return category; }
            @Override public BigDecimal getTotal() { return new BigDecimal(amount); }
            @Override public long getTxnCount() { return txnCount; }
        };
    }

    private static MonthFlowTotal flow(String ym, String flow, String amount) {
        return new MonthFlowTotal() {
            @Override public String getYm() { return ym; }
            @Override public String getFlow() { return flow; }
            @Override public BigDecimal getTotal() { return new BigDecimal(amount); }
        };
    }

    @Nested
    class ByCategory {

        @Test
        void computesPctOfTotalAndSortsByTotalDescending() {
            when(transactions.expenseTotalsForMonth(anyString())).thenReturn(List.of(
                    total("Groceries", "2500.00", 10),
                    total("Bills", "5000.00", 3),
                    total("Transport", "2500.00", 7)));

            CategorySummary s = service.byCategory(MONTH);

            assertThat(s.totalSpent()).isEqualByComparingTo("10000.00");
            assertThat(s.items()).extracting(CategorySummary.Item::category)
                    .containsExactly("Bills", "Groceries", "Transport");
            assertThat(s.items().get(0).pctOfTotal()).isEqualByComparingTo("50.0");
            assertThat(s.items().get(1).pctOfTotal()).isEqualByComparingTo("25.0");
            assertThat(s.items().get(1).txnCount()).isEqualTo(10);
        }

        @Test
        void pctOfTotalRoundsHalfUpToOneDecimal() {
            // 1000/3000 = 33.33…% → 33.3 ; 2000/3000 = 66.66…% → 66.7
            when(transactions.expenseTotalsForMonth(anyString())).thenReturn(List.of(
                    total("A", "1000.00", 1),
                    total("B", "2000.00", 1)));

            CategorySummary s = service.byCategory(MONTH);

            assertThat(s.items().get(0).pctOfTotal()).isEqualByComparingTo("66.7");
            assertThat(s.items().get(1).pctOfTotal()).isEqualByComparingTo("33.3");
        }

        @Test
        void zeroSpendMonthDoesNotDivideByZero() {
            when(transactions.expenseTotalsForMonth(anyString())).thenReturn(List.of());

            CategorySummary s = service.byCategory(MONTH);

            assertThat(s.totalSpent()).isEqualByComparingTo("0.00");
            assertThat(s.items()).isEmpty();
        }

        @Test
        void zeroTotalWithItemsGuardsPct() {
            // degenerate: a 0.00 expense row — pct must be 0, not an exception
            when(transactions.expenseTotalsForMonth(anyString())).thenReturn(List.of(
                    total("A", "0.00", 1)));

            assertThat(service.byCategory(MONTH).items().get(0).pctOfTotal())
                    .isEqualByComparingTo("0");
        }
    }

    @Nested
    class Trend {

        @Test
        void pivotsMonthFlowRowsIntoPoints() {
            when(transactions.monthFlowTotals(anyString(), anyString())).thenReturn(List.of(
                    flow("2025-03", "expense", "41200.00"),
                    flow("2025-03", "investment", "23000.00"),
                    flow("2025-04", "expense", "38000.00"),
                    flow("2025-04", "investment", "21000.00")));

            List<TrendPoint> pts = service.trend(YearMonth.of(2025, 3), YearMonth.of(2025, 4));

            assertThat(pts).containsExactly(
                    new TrendPoint("2025-03", new BigDecimal("41200.00"), new BigDecimal("23000.00")),
                    new TrendPoint("2025-04", new BigDecimal("38000.00"), new BigDecimal("21000.00")));
        }

        @Test
        void monthMissingAFlowGetsZeroForIt() {
            when(transactions.monthFlowTotals(anyString(), anyString())).thenReturn(List.of(
                    flow("2025-03", "expense", "41200.00")));   // no investment row

            List<TrendPoint> pts = service.trend(YearMonth.of(2025, 3), YearMonth.of(2025, 3));

            assertThat(pts).hasSize(1);
            assertThat(pts.get(0).totalInvested()).isEqualByComparingTo("0.00");
            assertThat(pts.get(0).totalSpent()).isEqualByComparingTo("41200.00");
        }

        @Test
        void pointsComeBackInMonthOrderEvenIfRowsArriveShuffled() {
            when(transactions.monthFlowTotals(anyString(), anyString())).thenReturn(List.of(
                    flow("2025-05", "expense", "1.00"),
                    flow("2025-03", "expense", "2.00"),
                    flow("2025-04", "investment", "3.00")));

            assertThat(service.trend(YearMonth.of(2025, 3), YearMonth.of(2025, 5)))
                    .extracting(TrendPoint::month)
                    .containsExactly("2025-03", "2025-04", "2025-05");
        }

        @Test
        void fromAfterToIsRejected() {
            assertThatThrownBy(() -> service.trend(YearMonth.of(2025, 5), YearMonth.of(2025, 3)))
                    .isInstanceOf(InvalidDateRangeException.class);
        }
    }
}
