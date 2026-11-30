package com.xpsb.eip.query;

import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TransactionQueryService;
import com.xpsb.eip.service.model.CategoryAverages;
import com.xpsb.eip.service.model.CategorySummary;
import com.xpsb.eip.service.model.CategoryTotals;
import com.xpsb.eip.service.model.CategoryTransactions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * QueryTools param validation + delegation + the transparency trace — no LLM involved.
 * These are the "bad month / bad category → structured error the model can recover from"
 * guards the spec calls for (§Testing).
 */
class QueryToolsTest {

    private final SummaryService summary = mock(SummaryService.class);
    private final TransactionQueryService txns = mock(TransactionQueryService.class);
    private QueryTools tools;

    @BeforeEach
    void setUp() {
        // a range with an interior gap (2026-02..04, -06 absent) to prove gaps are allowed
        when(summary.months()).thenReturn(List.of("2025-11", "2025-12", "2026-01", "2026-05", "2026-07"));
        tools = new QueryTools(summary, txns);
    }

    @Test
    void requireMonth_acceptsAnInRangeMonth_evenIfItIsAGapWithNoData() {
        assertThat(tools.requireMonth("2026-05")).isEqualTo(YearMonth.of(2026, 5));
        assertThat(tools.requireMonth("2026-03")).isEqualTo(YearMonth.of(2026, 3)); // gap, still in range
    }

    @Test
    void requireMonth_rejectsMalformed() {
        assertThatThrownBy(() -> tools.requireMonth("May 2026")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tools.requireMonth("2026-13")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tools.requireMonth(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requireMonth_rejectsOutOfRange_withTheRangeInTheMessage() {
        assertThatThrownBy(() -> tools.requireMonth("2019-01"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("2025-11").hasMessageContaining("2026-07");
        assertThatThrownBy(() -> tools.requireMonth("2030-01"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void requireCategory_acceptsThe11_rejectsOthers() {
        assertThat(tools.requireCategory("Groceries")).isEqualTo("Groceries");
        assertThatThrownBy(() -> tools.requireCategory("Food")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tools.requireCategory(null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void categoryBreakdown_delegatesAndRecordsAValidatedInvocation() {
        CategorySummary cs = new CategorySummary(new BigDecimal("100.00"), List.of());
        when(summary.byCategory(YearMonth.of(2026, 5))).thenReturn(cs);

        assertThat(tools.categoryBreakdown("2026-05")).isSameAs(cs);
        assertThat(tools.invocations()).singleElement().satisfies(inv -> {
            assertThat(inv.tool()).isEqualTo("category_breakdown");
            assertThat(inv.params()).containsEntry("month", "2026-05");
        });
    }

    @Test
    void listTransactions_requiresCategory_andPassesBlankOptionalsAsNull() {
        CategoryTransactions ct = new CategoryTransactions(BigDecimal.ZERO, 0, List.of());
        when(txns.transactionsFor(YearMonth.of(2026, 5), "Groceries", null, null)).thenReturn(ct);

        // blank category → rejected before any delegation
        assertThatThrownBy(() -> tools.listTransactions("2026-05", "  ", null, null))
                .isInstanceOf(IllegalArgumentException.class);

        // blank txnType coerces to null (all flows); status null stays null
        assertThat(tools.listTransactions("2026-05", "Groceries", " ", null)).isSameAs(ct);
        verify(txns).transactionsFor(YearMonth.of(2026, 5), "Groceries", null, null);

        assertThat(tools.invocations()).singleElement().satisfies(inv -> {
            assertThat(inv.tool()).isEqualTo("list_transactions");
            assertThat(inv.params()).containsEntry("month", "2026-05").containsEntry("category", "Groceries");
            assertThat(inv.params()).doesNotContainKey("txnType").doesNotContainKey("status"); // nulls dropped
        });
    }

    @Test
    void listMonths_returnsTheRange_andRecords() {
        assertThat(tools.listMonths()).containsExactly("2025-11", "2025-12", "2026-01", "2026-05", "2026-07");
        assertThat(tools.invocations()).singleElement()
                .satisfies(inv -> assertThat(inv.tool()).isEqualTo("list_months"));
    }

    @Test
    void failedValidation_recordsNoInvocation() {
        assertThatThrownBy(() -> tools.budgetVsActual("2019-01")).isInstanceOf(IllegalArgumentException.class);
        assertThat(tools.invocations()).isEmpty();   // only validated calls appear in the trace
    }

    @Test
    void sumCategories_monthForm_validatesAndDelegates() {
        CategoryTotals expected = new CategoryTotals(new CategoryTotals.Scope("2026-05", null, null),
                "expense", List.of(), new BigDecimal("13250.00"));
        when(summary.categoryTotals(List.of("Groceries", "Transport"),
                YearMonth.of(2026, 5), YearMonth.of(2026, 5), true)).thenReturn(expected);

        assertThat(tools.sumCategories(List.of("Groceries", "Transport"), "2026-05", null, null)).isSameAs(expected);
        assertThat(tools.invocations()).singleElement().satisfies(inv -> {
            assertThat(inv.tool()).isEqualTo("sum_categories");
            assertThat(inv.params()).containsEntry("month", "2026-05").containsKey("categories");
        });
    }

    @Test
    void sumCategories_rangeForm_delegates() {
        CategoryTotals expected = new CategoryTotals(new CategoryTotals.Scope(null, "2025-11", "2026-01"),
                "expense", List.of(), new BigDecimal("0.00"));
        when(summary.categoryTotals(List.of("Groceries"),
                YearMonth.of(2025, 11), YearMonth.of(2026, 1), false)).thenReturn(expected);

        assertThat(tools.sumCategories(List.of("Groceries"), null, "2025-11", "2026-01")).isSameAs(expected);
        assertThat(tools.invocations()).singleElement()
                .satisfies(inv -> assertThat(inv.params()).containsEntry("from", "2025-11").containsEntry("to", "2026-01"));
    }

    @Test
    void sumCategories_neitherOrBothScopes_throw() {
        assertThatThrownBy(() -> tools.sumCategories(List.of("Groceries"), null, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> tools.sumCategories(List.of("Groceries"), "2026-05", "2025-11", "2026-01"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void categoryAveragesTool_delegatesAndRecords() {
        CategoryAverages expected = new CategoryAverages(
                new CategoryAverages.Window("2025-07", "2026-06", 12),
                new CategoryAverages.Window("2025-03", "2026-06", 16), "2026-07", List.of(), null);
        when(summary.categoryAverages()).thenReturn(expected);

        assertThat(tools.categoryAverages()).isSameAs(expected);
        assertThat(tools.invocations()).singleElement()
                .satisfies(inv -> assertThat(inv.tool()).isEqualTo("category_averages"));
    }
}
