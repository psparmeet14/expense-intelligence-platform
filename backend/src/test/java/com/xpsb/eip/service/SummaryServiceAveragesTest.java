package com.xpsb.eip.service;

import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.service.model.CategoryAverages;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Category-averages math (Phase 3.2), all hand-computed. Covers the four correctness rules:
 * partial-month exclusion, zero-fill (a no-spend month is a real 0), mean AND median, and the
 * trailing-12 vs all-time window boundary. Plus budget-delta %, unbudgeted nulls, investment
 * separation, and the single-complete-month edge.
 */
class SummaryServiceAveragesTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-07-11T00:00:00Z"), ZoneOffset.UTC); // current = 2026-07
    private final TransactionRepository repo = mock(TransactionRepository.class);
    private final CategoryBudgetRepository budgets = mock(CategoryBudgetRepository.class);
    private final SummaryService service = new SummaryService(repo, budgets, clock);

    @BeforeEach
    void defaults() {
        when(budgets.activeOn(any())).thenReturn(List.of());
        when(repo.categoryMonthTotals(eq("investment"), anyString(), anyString())).thenReturn(List.of());
    }

    private static CategoryMonthTotal cmt(String ym, String category, String total) {
        return new CategoryMonthTotal() {
            public String getYm() { return ym; }
            public String getCategory() { return category; }
            public BigDecimal getTotal() { return new BigDecimal(total); }
        };
    }

    private static CategoryBudget budget(String category, String amount) {
        CategoryBudget b = mock(CategoryBudget.class);
        when(b.getCategory()).thenReturn(category);
        when(b.getMonthlyBudget()).thenReturn(new BigDecimal(amount));
        return b;
    }

    private CategoryAverages.Item cat(CategoryAverages avg, String category) {
        return avg.categories().stream().filter(i -> i.category().equals(category)).findFirst().orElseThrow();
    }

    @Test
    void excludesPartialMonth_zeroFills_andComputesBudgetDelta() {
        when(repo.months()).thenReturn(List.of("2026-04", "2026-05", "2026-06", "2026-07"));
        when(repo.categoryMonthTotals(eq("expense"), anyString(), anyString()))
                .thenReturn(List.of(cmt("2026-04", "Groceries", "1000"), cmt("2026-06", "Groceries", "2000")));
        CategoryBudget groceriesBudget = budget("Groceries", "3000");   // build before stubbing (no nested when)
        when(budgets.activeOn(any())).thenReturn(List.of(groceriesBudget));

        CategoryAverages avg = service.categoryAverages();

        assertThat(avg.excludedPartialMonth()).isEqualTo("2026-07");
        assertThat(avg.windowAll().from()).isEqualTo("2026-04");
        assertThat(avg.windowAll().to()).isEqualTo("2026-06");
        assertThat(avg.windowAll().months()).isEqualTo(3);

        CategoryAverages.Item g = cat(avg, "Groceries");
        // series [1000, 0 (May zero-filled), 2000] → mean 1000, median 1000
        assertThat(g.avg12()).isEqualByComparingTo("1000.00");
        assertThat(g.median12()).isEqualByComparingTo("1000.00");
        assertThat(g.avgAll()).isEqualByComparingTo("1000.00");
        assertThat(g.activeMonths12()).isEqualTo(2);                 // May had no spend
        assertThat(g.budget()).isEqualByComparingTo("3000.00");
        assertThat(g.avg12VsBudgetPct()).isEqualByComparingTo("-66.7"); // (1000-3000)/3000*100

        CategoryAverages.Item bills = cat(avg, "Bills");             // no data, no budget
        assertThat(bills.avg12()).isEqualByComparingTo("0.00");
        assertThat(bills.activeMonths12()).isZero();
        assertThat(bills.budget()).isNull();
        assertThat(bills.avg12VsBudgetPct()).isNull();
    }

    @Test
    void median_evenCount_isMeanOfTwoMiddle_andDivergesFromMean() {
        when(repo.months()).thenReturn(List.of("2026-03", "2026-04", "2026-05", "2026-06", "2026-07"));
        when(repo.categoryMonthTotals(eq("expense"), anyString(), anyString())).thenReturn(List.of(
                cmt("2026-03", "Transport", "100"), cmt("2026-04", "Transport", "200"),
                cmt("2026-05", "Transport", "300"), cmt("2026-06", "Transport", "1000")));

        CategoryAverages.Item t = cat(service.categoryAverages(), "Transport");
        // sorted [100,200,300,1000]: median (200+300)/2 = 250; mean 1600/4 = 400 (spiky)
        assertThat(t.median12()).isEqualByComparingTo("250.00");
        assertThat(t.avg12()).isEqualByComparingTo("400.00");
    }

    @Test
    void trailing12_excludesOlderMonths_driftShowsInAllTime_goldenNumber() {
        // 13 complete months (2025-06 .. 2026-06) + partial 2026-07
        when(repo.months()).thenReturn(List.of(
                "2025-06", "2025-07", "2025-08", "2025-09", "2025-10", "2025-11", "2025-12",
                "2026-01", "2026-02", "2026-03", "2026-04", "2026-05", "2026-06", "2026-07"));
        // a single 12000 spike in the oldest complete month, which the trailing-12 window drops
        when(repo.categoryMonthTotals(eq("expense"), anyString(), anyString()))
                .thenReturn(List.of(cmt("2025-06", "Transport", "12000")));

        CategoryAverages avg = service.categoryAverages();
        assertThat(avg.windowAll().months()).isEqualTo(13);
        assertThat(avg.windowAll().from()).isEqualTo("2025-06");
        assertThat(avg.window12().months()).isEqualTo(12);
        assertThat(avg.window12().from()).isEqualTo("2025-07");

        CategoryAverages.Item t = cat(avg, "Transport");
        assertThat(t.avg12()).isEqualByComparingTo("0.00");         // spike is outside trailing-12
        assertThat(t.avgAll()).isEqualByComparingTo("923.08");      // golden: 12000 / 13, HALF_UP
        assertThat(t.activeMonths12()).isZero();
    }

    @Test
    void investment_isSeparated_fromExpenseCategories() {
        when(repo.months()).thenReturn(List.of("2026-04", "2026-05", "2026-06", "2026-07"));
        when(repo.categoryMonthTotals(eq("expense"), anyString(), anyString())).thenReturn(List.of());
        when(repo.categoryMonthTotals(eq("investment"), anyString(), anyString())).thenReturn(List.of(
                cmt("2026-04", "Investment", "23000"), cmt("2026-05", "Investment", "23000"),
                cmt("2026-06", "Investment", "23000")));

        CategoryAverages avg = service.categoryAverages();

        assertThat(avg.investment().category()).isEqualTo("Investment");
        assertThat(avg.investment().avg12()).isEqualByComparingTo("23000.00");
        assertThat(avg.categories()).extracting(CategoryAverages.Item::category).doesNotContain("Investment");
        assertThat(avg.categories()).hasSize(10);                   // the 11 minus Investment
    }

    @Test
    void singleCompleteMonth_meanEqualsMedian_noDrift() {
        when(repo.months()).thenReturn(List.of("2026-06", "2026-07"));
        when(repo.categoryMonthTotals(eq("expense"), anyString(), anyString()))
                .thenReturn(List.of(cmt("2026-06", "Groceries", "500")));

        CategoryAverages avg = service.categoryAverages();
        assertThat(avg.windowAll().months()).isEqualTo(1);
        assertThat(avg.window12().months()).isEqualTo(1);

        CategoryAverages.Item g = cat(avg, "Groceries");
        assertThat(g.avg12()).isEqualByComparingTo("500.00");
        assertThat(g.avgAll()).isEqualByComparingTo("500.00");
        assertThat(g.median12()).isEqualByComparingTo("500.00");
        assertThat(g.activeMonths12()).isEqualTo(1);
    }

    @Test
    void categoriesSortedByAvg12Descending() {
        when(repo.months()).thenReturn(List.of("2026-05", "2026-06", "2026-07"));
        when(repo.categoryMonthTotals(eq("expense"), anyString(), anyString())).thenReturn(List.of(
                cmt("2026-05", "Groceries", "100"), cmt("2026-06", "Groceries", "100"),   // avg 100
                cmt("2026-05", "Transport", "500"), cmt("2026-06", "Transport", "500"),   // avg 500
                cmt("2026-05", "Bills", "600")));                                          // avg 300

        List<String> order = service.categoryAverages().categories().stream()
                .map(CategoryAverages.Item::category).limit(3).toList();
        assertThat(order).containsExactly("Transport", "Bills", "Groceries");
    }
}
