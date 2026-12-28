package com.xpsb.eip.service;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryTotal;
import com.xpsb.eip.service.model.Attention;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.service.model.ProjectionMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Spec §1.1 §8 — committed-aware run-rate. The Rent case (fixed → projection ==
 * recorded, NOT extrapolated) and the Eat Out case (variable → to-date pace ×
 * month length) are the two that prove the model is right. Clock is injected so
 * "today" is deterministic; repository mocked.
 */
class SummaryServiceRunRateTest {

    private static final LocalDate FROM = LocalDate.of(2025, 3, 1);

    private TransactionRepository transactions;
    private CategoryBudgetRepository budgets;

    @BeforeEach
    void setUp() {
        transactions = mock(TransactionRepository.class);
        budgets = mock(CategoryBudgetRepository.class);
    }

    /** Service whose "today" is fixed at the given date (UTC, so the date is exact). */
    private SummaryService serviceAsOf(LocalDate today) {
        Clock clock = Clock.fixed(today.atStartOfDay(ZoneOffset.UTC).toInstant(), ZoneOffset.UTC);
        return new SummaryService(transactions, budgets, clock);
    }

    private static CategoryBudget budget(String category, long amount) {
        return new CategoryBudget(category, FROM, BigDecimal.valueOf(amount));
    }

    private static CategoryTotal total(String category, String amount) {
        return new CategoryTotal() {
            @Override public String getCategory() { return category; }
            @Override public BigDecimal getTotal() { return new BigDecimal(amount); }
            @Override public long getTxnCount() { return 1; }
        };
    }

    private void givenBudgets(CategoryBudget... bs) {
        when(budgets.activeOn(any())).thenReturn(List.of(bs));
    }

    private void givenFullMonth(CategoryTotal... ts) {
        when(transactions.categoryTotalsForMonth(anyString())).thenReturn(List.of(ts));
    }

    private void givenToDate(CategoryTotal... ts) {
        when(transactions.categoryTotalsToDate(anyString(), any())).thenReturn(List.of(ts));
    }

    private BudgetVsActualItem item(SummaryService service, YearMonth month, String category) {
        return service.budgetVsActual(month).stream()
                .filter(i -> i.category().equals(category)).findFirst().orElseThrow();
    }

    // ---- THE Rent case: fixed is NOT extrapolated -------------------------

    @Test
    void fixedCategoryProjectsRecordedAmount_notExtrapolated() {
        // Rent ₹23,000 paid on day 1; today is day 7 of 31.
        givenBudgets(budget("Rent", 23000));
        givenFullMonth(total("Rent", "23000.00"));
        givenToDate(total("Rent", "23000.00"));

        var rent = item(serviceAsOf(LocalDate.of(2026, 7, 7)), YearMonth.of(2026, 7), "Rent");

        // NOT 23000/7×31 = 101,857 — that's the naive-linear bug this feature fixes.
        assertThat(rent.projectedActual()).isEqualByComparingTo("23000.00");
        assertThat(rent.projectedPctUsed()).isEqualByComparingTo("100.0");
        assertThat(rent.projectedStatus()).isEqualTo(BudgetStatus.UNDER);   // cap, exactly on budget
        assertThat(rent.actual()).isEqualByComparingTo("23000.00");         // to-date unchanged
    }

    // ---- Phase 14: what needs attention, first ----------------------------

    @Test
    void overThenHeadingOver_comeFirst_andAnInvestmentNotMadeYetIsNoProblem() {
        givenBudgets(budget("Rent", 25000), budget("Investment", 20000), budget("Eat Out/Order", 9500), budget("Transport", 5000),
                budget("Groceries", 7000));
        CategoryTotal[] spent = {total("Groceries", "7450.00"), total("Transport", "3100.00"), total("Eat Out/Order", "3950.00")};
        givenFullMonth(spent);
        givenToDate(spent);

        assertThat(serviceAsOf(LocalDate.of(2026, 7, 15)).budgetVsActual(YearMonth.of(2026, 7)))
                .extracting(BudgetVsActualItem::category, i -> Attention.of(i, true))
                .containsExactly(tuple("Groceries", Attention.OVER), tuple("Transport", Attention.HEADING_OVER),   // 6,407 of 5,000
                        tuple("Rent", Attention.NONE), tuple("Eat Out/Order", Attention.NONE), tuple("Investment", Attention.NONE));
    }

    // ---- The Eat Out case: variable IS extrapolated (and status flips) ----

    @Test
    void variableCategoryExtrapolatesToDatePace_andStatusFlipsToOver() {
        // Eat Out ₹2,100 over 7 days; budget ₹8,000. To-date is UNDER, pace is OVER.
        givenBudgets(budget("Eat Out/Order", 8000));
        givenFullMonth(total("Eat Out/Order", "2100.00"));
        givenToDate(total("Eat Out/Order", "2100.00"));

        var eat = item(serviceAsOf(LocalDate.of(2026, 7, 7)), YearMonth.of(2026, 7), "Eat Out/Order");

        assertThat(eat.actual()).isEqualByComparingTo("2100.00");
        assertThat(eat.status()).isEqualTo(BudgetStatus.UNDER);             // under so far
        assertThat(eat.projectedActual()).isEqualByComparingTo("9300.00"); // 2100/7×31
        assertThat(eat.projectedPctUsed()).isEqualByComparingTo("116.3");  // 9300/8000
        assertThat(eat.projectedStatus()).isEqualTo(BudgetStatus.OVER);    // ...on pace to blow it
    }

    @Test
    void variableExcludesPrefilledFutureRows_fromTheExtrapolationBase() {
        // full-month has a future-dated row (2100 + a future 5000 = 7100), but the
        // to-date base is only 2100 → projection extrapolates 2100, not 7100.
        givenBudgets(budget("Eat Out/Order", 8000));
        givenFullMonth(total("Eat Out/Order", "7100.00"));
        givenToDate(total("Eat Out/Order", "2100.00"));

        var eat = item(serviceAsOf(LocalDate.of(2026, 7, 7)), YearMonth.of(2026, 7), "Eat Out/Order");

        assertThat(eat.projectedActual()).isEqualByComparingTo("9300.00");  // from 2100, not 7100
    }

    @Test
    void investmentIsFixedTarget_projectsRecordedAmount() {
        givenBudgets(budget("Investment", 23000));
        givenFullMonth(total("Investment", "25500.00"));
        givenToDate(total("Investment", "25500.00"));

        var inv = item(serviceAsOf(LocalDate.of(2026, 7, 7)), YearMonth.of(2026, 7), "Investment");

        assertThat(inv.projectedActual()).isEqualByComparingTo("25500.00"); // fixed, not ×31/7
        assertThat(inv.projectedStatus()).isEqualTo(BudgetStatus.MET);      // target, exceeds
    }

    // ---- Complete month: projection == actual -----------------------------

    @Test
    void completeMonthProjectionEqualsActual() {
        givenBudgets(budget("Groceries", 5000));
        givenFullMonth(total("Groceries", "4200.00"));   // to-date query not used for a past month

        // today is July; query May (complete)
        var may = item(serviceAsOf(LocalDate.of(2026, 7, 7)), YearMonth.of(2026, 5), "Groceries");

        assertThat(may.actual()).isEqualByComparingTo("4200.00");
        assertThat(may.projectedActual()).isEqualByComparingTo("4200.00");
        assertThat(may.projectedStatus()).isEqualTo(may.status());
    }

    // ---- Calendar correctness: 31- vs 30-day months -----------------------

    @Test
    void usesRealCalendarMonthLength() {
        givenBudgets(budget("Transport", 7000));
        givenFullMonth(total("Transport", "1000.00"));
        givenToDate(total("Transport", "1000.00"));

        // June has 30 days; on day 10 → 1000/10×30 = 3000
        var june = item(serviceAsOf(LocalDate.of(2026, 6, 10)), YearMonth.of(2026, 6), "Transport");
        assertThat(june.projectedActual()).isEqualByComparingTo("3000.00");

        // July has 31 days; on day 10 → 1000/10×31 = 3100
        var july = item(serviceAsOf(LocalDate.of(2026, 7, 10)), YearMonth.of(2026, 7), "Transport");
        assertThat(july.projectedActual()).isEqualByComparingTo("3100.00");
    }

    @Test
    void firstDayDoesNotDivideByZero() {
        givenBudgets(budget("Groceries", 5000));
        givenFullMonth(total("Groceries", "300.00"));
        givenToDate(total("Groceries", "300.00"));

        // day 1 → daysElapsed=1, projection = 300/1×31 = 9300 (no crash)
        var g = item(serviceAsOf(LocalDate.of(2026, 7, 1)), YearMonth.of(2026, 7), "Groceries");
        assertThat(g.projectedActual()).isEqualByComparingTo("9300.00");
    }

    @Test
    void daysElapsedZeroGuard_returnsActualNotDivideByZero() {
        // daysElapsed=0 can't occur via budgetVsActual (day-of-month >= 1), but the
        // §6 guard must still hold: a variable category returns actual, no divide.
        SummaryService service = serviceAsOf(LocalDate.of(2026, 7, 7));
        var meta = new ProjectionMeta(true, 0, 31);   // partial, zero days elapsed

        BigDecimal projected = service.project(
                "Groceries", new BigDecimal("500.00"), new BigDecimal("500.00"), meta);

        assertThat(projected).isEqualByComparingTo("500.00");   // == actual, no exception
    }

    @Test
    void zeroActualVariableCategoryProjectsZero_noNaN() {
        // Shopping & Salon (variable) with nothing to-date must not divide-by-zero
        // or produce NaN — flat zero projection, pctUsed 0.
        givenBudgets(budget("Shopping & Salon", 15000));
        givenFullMonth(total("Shopping & Salon", "0.00"));
        givenToDate(total("Shopping & Salon", "0.00"));

        var s = item(serviceAsOf(LocalDate.of(2026, 7, 7)), YearMonth.of(2026, 7), "Shopping & Salon");

        assertThat(s.actual()).isEqualByComparingTo("0.00");
        assertThat(s.pctUsed()).isEqualByComparingTo("0.0");
        assertThat(s.projectedActual()).isEqualByComparingTo("0.00");
        assertThat(s.projectedPctUsed()).isEqualByComparingTo("0.0");
        assertThat(s.projectedStatus()).isEqualTo(BudgetStatus.UNDER);
    }

    // ---- Projection metadata ---------------------------------------------

    @Test
    void projectionMetaPartialForCurrentMonthCompleteOtherwise() {
        SummaryService service = serviceAsOf(LocalDate.of(2026, 7, 7));

        ProjectionMeta current = service.projectionMeta(YearMonth.of(2026, 7));
        assertThat(current.partialMonth()).isTrue();
        assertThat(current.daysElapsed()).isEqualTo(7);
        assertThat(current.daysInMonth()).isEqualTo(31);

        ProjectionMeta past = service.projectionMeta(YearMonth.of(2026, 5));
        assertThat(past.partialMonth()).isFalse();
        assertThat(past.daysElapsed()).isEqualTo(31);   // fully elapsed
        assertThat(past.daysInMonth()).isEqualTo(31);
        assertThat(past.behind()).isFalse();            // freshness is a current-month signal
        assertThat(past.lastEntry()).isNull();
    }

    // ---- Phase 13.1 freshness: a behind month is measured to its last entry ----

    private static final LocalDate JUL_13 = LocalDate.of(2026, 7, 13);
    private static final LocalDate JUL_5 = LocalDate.of(2026, 7, 5);

    @Test
    void lastEntryYesterday_metaUnchanged_countsToToday() {
        when(transactions.lastEntryOnOrBefore(JUL_13)).thenReturn(JUL_13.minusDays(1));

        ProjectionMeta meta = serviceAsOf(JUL_13).projectionMeta(YearMonth.of(2026, 7));

        assertThat(meta.daysElapsed()).isEqualTo(13);
        assertThat(meta.asOf()).isEqualTo(JUL_13);
        assertThat(meta.behind()).isFalse();
        assertThat(meta.behindDays()).isEqualTo(1);
    }

    @Test
    void behind_metaCountsToTheLastEntry() {
        when(transactions.lastEntryOnOrBefore(JUL_13)).thenReturn(JUL_5);

        ProjectionMeta meta = serviceAsOf(JUL_13).projectionMeta(YearMonth.of(2026, 7));

        assertThat(meta.partialMonth()).isTrue();
        assertThat(meta.daysElapsed()).isEqualTo(5);
        assertThat(meta.asOf()).isEqualTo(JUL_5);
        assertThat(meta.lastEntry()).isEqualTo(JUL_5);
        assertThat(meta.behindDays()).isEqualTo(8);
        assertThat(meta.behind()).isTrue();
    }

    @Test
    void behind_paceIsSpendToTheLastEntry_overTheDaysItCovers() {
        // Eat Out ₹1,000 recorded up to the 5th; today is the 13th. The 6th–13th aren't
        // recorded yet, so the pace is 1,000 / 5 days — not 1,000 / 13 (which would read as
        // a slow month just because nothing was entered).
        when(transactions.lastEntryOnOrBefore(JUL_13)).thenReturn(JUL_5);
        givenBudgets(budget("Eat Out/Order", 8000), budget("Rent", 23000));
        givenFullMonth(total("Eat Out/Order", "1000.00"), total("Rent", "23000.00"));
        when(transactions.categoryTotalsToDate("2026-07", JUL_5))
                .thenReturn(List.of(total("Eat Out/Order", "1000.00"), total("Rent", "23000.00")));

        SummaryService service = serviceAsOf(JUL_13);
        var eat = item(service, YearMonth.of(2026, 7), "Eat Out/Order");
        var rent = item(service, YearMonth.of(2026, 7), "Rent");

        assertThat(eat.actual()).isEqualByComparingTo("1000.00");
        assertThat(eat.projectedActual()).isEqualByComparingTo("6200.00");   // 1000/5×31
        assertThat(rent.projectedActual()).isEqualByComparingTo("23000.00"); // lump: face value
    }

    @Test
    void behind_withNoEntryYetThisMonth_projectsActualOnly() {
        LocalDate aug3 = LocalDate.of(2026, 8, 3);
        when(transactions.lastEntryOnOrBefore(aug3)).thenReturn(LocalDate.of(2026, 7, 29));
        givenBudgets(budget("Eat Out/Order", 8000));
        givenFullMonth();
        givenToDate();

        SummaryService service = serviceAsOf(aug3);
        ProjectionMeta meta = service.projectionMeta(YearMonth.of(2026, 8));
        var eat = item(service, YearMonth.of(2026, 8), "Eat Out/Order");

        assertThat(meta.daysElapsed()).isZero();
        assertThat(meta.behind()).isTrue();
        assertThat(eat.projectedActual()).isEqualByComparingTo("0.00");
    }

    // ---- Review fix: the month list always offers the current month --------

    @Test
    void months_alwaysIncludeTheCurrentMonth_evenBeforeAnythingIsRecordedInIt() {
        // 3 Jan, nothing logged for January yet: the Overview must still be able to open on it
        // (that's where "behind" is shown). Months with data — future pre-filled ones included —
        // stay, in order.
        when(transactions.months()).thenReturn(List.of("2025-11", "2025-12", "2026-02"));

        assertThat(serviceAsOf(LocalDate.of(2026, 1, 3)).months())
                .containsExactly("2025-11", "2025-12", "2026-01", "2026-02");
        assertThat(serviceAsOf(LocalDate.of(2025, 12, 20)).months())
                .containsExactly("2025-11", "2025-12", "2026-02");   // already there: not repeated
    }
}
