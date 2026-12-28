package com.xpsb.eip.service;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryTotal;
import com.xpsb.eip.service.model.Attention;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.service.model.Commitments;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Spec §6: budget status logic (cap under/over, target met/short), the delta
 * sign convention, pctUsed math, zero-actual and unbudgeted-category handling.
 * Pure unit tests — repositories mocked, no DB.
 */
class SummaryServiceTest {

    private static final YearMonth MONTH = YearMonth.of(2026, 5);
    private static final LocalDate FROM = LocalDate.of(2025, 8, 1);

    private TransactionRepository transactions;
    private CategoryBudgetRepository budgets;
    private SummaryService service;

    @BeforeEach
    void setUp() {
        transactions = mock(TransactionRepository.class);
        budgets = mock(CategoryBudgetRepository.class);
        service = new SummaryService(transactions, budgets);
    }

    private void given(List<CategoryBudget> activeBudgets, Map<String, BigDecimal> actuals) {
        when(budgets.activeOn(any())).thenReturn(activeBudgets);
        when(transactions.categoryTotalsForMonth(anyString())).thenReturn(
                actuals.entrySet().stream().map(e -> (CategoryTotal) new CategoryTotal() {
                    @Override public String getCategory() { return e.getKey(); }
                    @Override public BigDecimal getTotal() { return e.getValue(); }
                    @Override public long getTxnCount() { return 1; }
                }).toList());
    }

    private static CategoryBudget budget(String category, long amount) {
        return new CategoryBudget(category, FROM, BigDecimal.valueOf(amount));
    }

    private BudgetVsActualItem item(String category) {
        return service.budgetVsActual(MONTH).stream()
                .filter(i -> i.category().equals(category)).findFirst().orElseThrow();
    }

    @Nested
    class CapCategories {

        @Test
        void underBudgetIsUNDER_deltaIsMoneyLeft() {
            given(List.of(budget("Groceries", 5000)), Map.of("Groceries", new BigDecimal("3200.00")));
            var it = item("Groceries");
            assertThat(it.goalType()).isEqualTo(GoalType.CAP);
            assertThat(it.status()).isEqualTo(BudgetStatus.UNDER);
            assertThat(it.delta()).isEqualByComparingTo("1800.00");   // positive = good
            assertThat(it.pctUsed()).isEqualByComparingTo("64.0");
        }

        @Test
        void overBudgetIsOVER_deltaGoesNegative() {
            // the spec's own worked example: 5380 vs 5000 → delta -380, pctUsed 107.6
            given(List.of(budget("Groceries", 5000)), Map.of("Groceries", new BigDecimal("5380.00")));
            var it = item("Groceries");
            assertThat(it.status()).isEqualTo(BudgetStatus.OVER);
            assertThat(it.delta()).isEqualByComparingTo("-380.00");
            assertThat(it.pctUsed()).isEqualByComparingTo("107.6");
        }

        @Test
        void exactlyOnBudgetCountsAsUNDER() {
            given(List.of(budget("Transport", 7000)), Map.of("Transport", new BigDecimal("7000.00")));
            var it = item("Transport");
            assertThat(it.status()).isEqualTo(BudgetStatus.UNDER);
            assertThat(it.delta()).isEqualByComparingTo("0.00");
            assertThat(it.pctUsed()).isEqualByComparingTo("100.0");
        }
    }

    @Nested
    class TargetCategories {

        @Test
        void investmentMeetingTargetIsMET() {
            given(List.of(budget("Investment", 23000)), Map.of("Investment", new BigDecimal("23000.00")));
            var it = item("Investment");
            assertThat(it.goalType()).isEqualTo(GoalType.TARGET);
            assertThat(it.status()).isEqualTo(BudgetStatus.MET);
            assertThat(it.delta()).isEqualByComparingTo("0.00");
            assertThat(it.pctUsed()).isEqualByComparingTo("100.0");
        }

        @Test
        void investmentExceedingTargetIsMET_deltaPositive() {
            given(List.of(budget("Investment", 23000)), Map.of("Investment", new BigDecimal("25000.00")));
            var it = item("Investment");
            assertThat(it.status()).isEqualTo(BudgetStatus.MET);
            assertThat(it.delta()).isEqualByComparingTo("2000.00");   // ahead of target = good
        }

        @Test
        void investmentBelowTargetIsSHORT_deltaNegative() {
            given(List.of(budget("Investment", 23000)), Map.of("Investment", new BigDecimal("18000.00")));
            var it = item("Investment");
            assertThat(it.status()).isEqualTo(BudgetStatus.SHORT);
            assertThat(it.delta()).isEqualByComparingTo("-5000.00");  // short = bad = negative
            assertThat(it.pctUsed()).isEqualByComparingTo("78.3");    // 18000/23000 → 78.26… → 78.3
        }
    }

    @Nested
    class Membership {

        @Test
        void budgetedCategoryWithNoTransactionsAppearsWithZeroActual() {
            given(List.of(budget("Shopping & Salon", 15000)), Map.of());
            var it = item("Shopping & Salon");
            assertThat(it.actual()).isEqualByComparingTo("0.00");
            assertThat(it.status()).isEqualTo(BudgetStatus.UNDER);
            assertThat(it.pctUsed()).isEqualByComparingTo("0.0");
        }

        @Test
        void unbudgetedCategoryIsOmittedEvenWithSpend() {
            // Rent has spend but no seeded budget → must not appear (spec §3)
            given(List.of(budget("Groceries", 5000)),
                    Map.of("Groceries", new BigDecimal("100.00"), "Rent", new BigDecimal("11100.00")));
            assertThat(service.budgetVsActual(MONTH))
                    .extracting(BudgetVsActualItem::category)
                    .containsExactly("Groceries");
        }

        @Test
        void capsOrderedByBudgetDescending_targetLast() {
            given(List.of(
                            budget("Groceries", 5000),
                            budget("Investment", 23000),
                            budget("Bills", 30000),
                            budget("Eat Out/Order", 8000)),
                    Map.of("Investment", new BigDecimal("23000")));
            assertThat(service.budgetVsActual(MONTH))
                    .extracting(BudgetVsActualItem::category)
                    .containsExactly("Bills", "Eat Out/Order", "Groceries", "Investment");
        }

        @Test
        void whatNeedsAttentionComesFirst_aMissedInvestmentIncluded() {
            // Phase 14, an ended month: one over, the investment missed, the rest as before.
            given(List.of(
                            budget("Groceries", 5000),
                            budget("Investment", 23000),
                            budget("Bills", 26000),
                            budget("Eat Out/Order", 6500)),
                    Map.of("Groceries", new BigDecimal("5450"), "Investment", new BigDecimal("20000")));
            assertThat(service.budgetVsActual(MONTH))
                    .extracting(BudgetVsActualItem::category, i -> Attention.of(i, false))
                    .containsExactly(tuple("Groceries", Attention.OVER), tuple("Investment", Attention.SHORT),
                            tuple("Bills", Attention.NONE), tuple("Eat Out/Order", Attention.NONE));
        }

        @Test
        void commitments_eachCountsAsPaidUpToItsOwnAmount() {
            given(List.of(
                            budget("Groceries", 5000),
                            budget("Investment", 20000),
                            budget("Rent", 25000),
                            budget("Bills", 3500)),
                    Map.of("Groceries", new BigDecimal("5450"), "Investment", new BigDecimal("20000"),
                            "Bills", new BigDecimal("4250")));   // over by 750; Rent isn't paid
            Commitments all = Commitments.of(service.budgetVsActual(MONTH));
            assertThat(all.total()).isEqualByComparingTo("48500");
            assertThat(all.paid()).isEqualByComparingTo("23500");
        }

        @Test
        void commitments_noneSet_saysNothing() {
            given(List.of(budget("Groceries", 5000)), Map.of());
            assertThat(Commitments.of(service.budgetVsActual(MONTH))).isNull();
        }
    }

    @Nested
    class Math {

        @Test
        void pctUsedRoundsHalfUpToOneDecimal() {
            // 1234.56 / 10000 = 12.3456% → 12.3 ; 1256 / 10000 = 12.56% → 12.6
            given(List.of(budget("Bills", 10000)), Map.of("Bills", new BigDecimal("1234.56")));
            assertThat(item("Bills").pctUsed()).isEqualByComparingTo("12.3");

            given(List.of(budget("Bills", 10000)), Map.of("Bills", new BigDecimal("1256.00")));
            assertThat(item("Bills").pctUsed()).isEqualByComparingTo("12.6");
        }

        @Test
        void zeroBudgetDoesNotDivideByZero() {
            given(List.of(budget("Bills", 0)), Map.of("Bills", new BigDecimal("500.00")));
            assertThat(item("Bills").pctUsed()).isEqualByComparingTo("0");
        }

        @Test
        void goalTypeConfigIsInvestmentTargetRestCap() {
            assertThat(service.goalTypeOf("Investment")).isEqualTo(GoalType.TARGET);
            assertThat(service.goalTypeOf("Groceries")).isEqualTo(GoalType.CAP);
            assertThat(service.goalTypeOf("Bills")).isEqualTo(GoalType.CAP);
        }
    }
}
