package com.xpsb.eip.salary;

import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Phase 12 month card, arithmetic pinned with a fixed clock (2026-12-06 → 26 days left of 31,
 * today included). Base scenario, salary ₹1,00,000 (all figures invented):
 * <pre>
 *  Dec so far   Home 30,000 · Rent 12,000 · Eat Out 1,500 · Transport 1,000 → spent 44,500
 *               invested 20,000                                  → left 35,500 (35.5%)
 *  Nov          Home 30,000 · Rent 12,000 · invested 20,000       → nothing still committed
 *  Jun–Nov      Shopping 20,000/2,000/1,500/75,000/35,000/1,600 → median 11,000
 *               Eat Out 8,000 every month                          → median  8,000
 *               (Rent/Home rows present but excluded)              → typical month 19,000
 *  perDay    = 35,500 / 26                        = 1,365.38
 *  projected = 35,500 − 19,000 × 26 / 31          = 19,564.52
 * </pre>
 */
class SalaryMonthServiceTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Clock DEC_6 = Clock.fixed(LocalDate.of(2026, 12, 6).atStartOfDay(IST).toInstant(), IST);
    private static final YearMonth DEC = YearMonth.of(2026, 12);
    private static final YearMonth NOV = YearMonth.of(2026, 11);
    private static final List<String> MONTHS = List.of("2026-06", "2026-07", "2026-08", "2026-09", "2026-10", "2026-11", "2026-12");

    private SalaryService salary;
    private TransactionRepository txns;
    private SalaryMonthService service;
    private List<CategoryMonthTotal> decExpense;

    @BeforeEach
    void setUp() {
        salary = mock(SalaryService.class);
        txns = mock(TransactionRepository.class);
        UserProfileRepository profiles = mock(UserProfileRepository.class);
        UserProfile profile = mock(UserProfile.class);
        lenient().when(profile.getSavingsTargetPct()).thenReturn(new BigDecimal("20.00"));
        lenient().when(profiles.findById(UserProfileRepository.SINGLETON_ID)).thenReturn(Optional.of(profile));
        service = new SalaryMonthService(salary, txns, profiles, DEC_6);

        lenient().when(salary.salaryFor(DEC)).thenReturn(new BigDecimal("100000.00"));
        lenient().when(salary.salaryFor(NOV)).thenReturn(new BigDecimal("100000.00"));
        lenient().when(txns.months()).thenReturn(MONTHS);

        decExpense = new ArrayList<>(List.of(row("2026-12", "Home", 30000), row("2026-12", "Rent", 12000),
                row("2026-12", "Eat Out/Order", 1500), row("2026-12", "Transport", 1000)));
        lenient().when(txns.categoryMonthTotals("expense", "2026-12", "2026-12")).thenAnswer(i -> decExpense);
        lenient().when(txns.categoryMonthTotals("investment", "2026-12", "2026-12"))
                .thenReturn(List.of(row("2026-12", "Investment", 20000)));
        lenient().when(txns.categoryMonthTotals("expense", "2026-11", "2026-11")).thenReturn(List.of(
                row("2026-11", "Home", 30000), row("2026-11", "Rent", 12000), row("2026-11", "Eat Out/Order", 8000)));
        lenient().when(txns.categoryMonthTotals("investment", "2026-11", "2026-11"))
                .thenReturn(List.of(row("2026-11", "Investment", 20000)));

        List<CategoryMonthTotal> window = new ArrayList<>();
        int[] shopping = {20000, 2000, 1500, 75000, 35000, 1600};
        for (int i = 0; i < 6; i++) {
            String ym = MONTHS.get(i);
            window.add(row(ym, "Shopping & Salon", shopping[i]));
            window.add(row(ym, "Eat Out/Order", 8000));
            window.add(row(ym, "Rent", 12000));
            window.add(row(ym, "Home", 30000));
        }
        lenient().when(txns.categoryMonthTotals("expense", "2026-06", "2026-11")).thenReturn(window);
    }

    @Test
    void currentMonth_leftPerDayTypicalMonthAndForecast() {
        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.current()).isTrue();
        assertThat(v.spent()).isEqualByComparingTo("44500");
        assertThat(v.invested()).isEqualByComparingTo("20000");
        assertThat(v.left()).isEqualByComparingTo("35500");
        assertThat(v.kept()).isEqualByComparingTo("55500");    // salary − spent: invested + left
        assertThat(v.keptPct()).isEqualByComparingTo("55.5");
        assertThat(v.daysLeft()).isEqualTo(26);
        assertThat(v.daysInMonth()).isEqualTo(31);
        assertThat(v.committed()).isEqualByComparingTo("0");
        assertThat(v.committedItems()).isEmpty();
        assertThat(v.spendable()).isEqualByComparingTo("35500");   // left − committed
        assertThat(v.perDay()).isEqualByComparingTo("1365.38");
        assertThat(v.typicalMonth()).isEqualByComparingTo("19000");   // medians; Rent/Home excluded
        assertThat(v.projectedLeft()).isEqualByComparingTo("19564.52");
        assertThat(v.savingsTargetPct()).isEqualByComparingTo("20");
    }

    @Test
    void lumpsNotYetPaid_areHeldBack_andAPartlyPaidOneHoldsTheRest() {
        decExpense.removeIf(r -> r.getCategory().equals("Rent"));
        decExpense.removeIf(r -> r.getCategory().equals("Home"));
        decExpense.add(row("2026-12", "Home", 20000));   // 20k of last month's 30k so far
        when(txns.categoryMonthTotals("investment", "2026-12", "2026-12")).thenReturn(List.of());

        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.committedItems()).extracting(SalaryMonthService.Committed::category, c -> c.amount().intValue())
                .containsExactly(tuple("Home", 10000), tuple("Rent", 12000), tuple("Investment", 20000));
        assertThat(v.committed()).isEqualByComparingTo("42000");
        // left = 100,000 − 22,500 spent; spendable = left − committed = 35,500 → same per-day as before
        assertThat(v.left()).isEqualByComparingTo("77500");
        assertThat(v.spendable()).isEqualByComparingTo("35500");
        assertThat(v.perDay()).isEqualByComparingTo("1365.38");
    }

    @Test
    void pastMonth_reportsWhatWasSaved_withoutCurrentMonthFields() {
        SalaryMonthService.MonthView v = service.month(NOV);

        assertThat(v.current()).isFalse();
        assertThat(v.left()).isEqualByComparingTo("30000");   // 100,000 − 50,000 − 20,000
        assertThat(v.kept()).isEqualByComparingTo("50000");   // investments count as kept
        assertThat(v.keptPct()).isEqualByComparingTo("50.0");
        assertThat(v.daysLeft()).isNull();
        assertThat(v.perDay()).isNull();
        assertThat(v.projectedLeft()).isNull();
    }

    @Test
    void pastMonth_investedMoreThanWasLeft_stillKeptTheDifference() {
        when(txns.categoryMonthTotals("expense", "2026-11", "2026-11")).thenReturn(List.of(row("2026-11", "Shopping & Salon", 92000)));
        when(txns.categoryMonthTotals("investment", "2026-11", "2026-11")).thenReturn(List.of(row("2026-11", "Investment", 15000)));

        SalaryMonthService.MonthView v = service.month(NOV);

        assertThat(v.left()).isEqualByComparingTo("-7000");   // 100,000 − 92,000 − 15,000
        assertThat(v.kept()).isEqualByComparingTo("8000");
        assertThat(v.keptPct()).isEqualByComparingTo("8.0");
    }

    @Test
    void pastMonth_spentMoreThanTheSalary_keptIsNegative() {
        when(txns.categoryMonthTotals("expense", "2026-11", "2026-11")).thenReturn(List.of(row("2026-11", "Shopping & Salon", 105000)));
        when(txns.categoryMonthTotals("investment", "2026-11", "2026-11")).thenReturn(List.of());

        SalaryMonthService.MonthView v = service.month(NOV);

        assertThat(v.kept()).isEqualByComparingTo("-5000");
        assertThat(v.keptPct()).isEqualByComparingTo("-5.0");
    }

    @Test
    void noSalary_stillReportsSpending_butNoSalaryFigures() {
        when(salary.salaryFor(DEC)).thenReturn(null);

        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.salary()).isNull();
        assertThat(v.left()).isNull();
        assertThat(v.kept()).isNull();
        assertThat(v.perDay()).isNull();
        assertThat(v.spent()).isEqualByComparingTo("44500");
    }

    @Test
    void noHistory_meansNoForecast_butPerDayStillWorks() {
        when(txns.months()).thenReturn(List.of("2026-12"));

        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.typicalMonth()).isNull();
        assertThat(v.projectedLeft()).isNull();
        assertThat(v.perDay()).isEqualByComparingTo("1365.38");
    }

    // ---- Phase 13.1 freshness ----------------------------------------------

    private static final LocalDate DEC_6_DATE = LocalDate.of(2026, 12, 6);

    @Test
    void lastEntryYesterday_isCurrent_daysLeftCountToday() {
        when(txns.lastEntryOnOrBefore(DEC_6_DATE)).thenReturn(LocalDate.of(2026, 12, 5));

        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.behind()).isFalse();
        assertThat(v.behindDays()).isEqualTo(1);
        assertThat(v.lastEntry()).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(v.daysLeft()).isEqualTo(26);
        assertThat(v.perDay()).isEqualByComparingTo("1365.38");
    }

    @Test
    void behind_perDayAndForecastSpreadOverTheDaysAfterTheLastEntry() {
        // Last entry the 3rd, today the 6th: the 4th–31st are still to be accounted for.
        when(txns.lastEntryOnOrBefore(DEC_6_DATE)).thenReturn(LocalDate.of(2026, 12, 3));

        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.behind()).isTrue();
        assertThat(v.behindDays()).isEqualTo(3);
        assertThat(v.lastEntry()).isEqualTo(LocalDate.of(2026, 12, 3));
        assertThat(v.daysLeft()).isEqualTo(28);                          // 31 − 3
        assertThat(v.spendable()).isEqualByComparingTo("35500");         // same money, more days
        assertThat(v.perDay()).isEqualByComparingTo("1267.86");          // 35,500 / 28
        assertThat(v.projectedLeft()).isEqualByComparingTo("18338.71");  // 35,500 − 19,000 × 28 / 31
    }

    @Test
    void behind_withNoEntryYetThisMonth_theWholeMonthIsLeft() {
        when(txns.lastEntryOnOrBefore(DEC_6_DATE)).thenReturn(LocalDate.of(2026, 11, 28));

        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.behind()).isTrue();
        assertThat(v.daysLeft()).isEqualTo(31);
        assertThat(v.perDay()).isEqualByComparingTo("1145.16");          // 35,500 / 31
    }

    @Test
    void overspent_spendableIsNegative_andPastMonthsHaveNone() {
        decExpense.add(row("2026-12", "Shopping & Salon", 50000));   // 35,500 left − 50,000

        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.spendable()).isEqualByComparingTo("-14500");
        assertThat(v.perDay()).isEqualByComparingTo("-557.69");          // −14,500 / 26
        assertThat(service.month(NOV).spendable()).isNull();
    }

    @Test
    void pastMonth_carriesNoFreshnessSignal() {
        when(txns.lastEntryOnOrBefore(DEC_6_DATE)).thenReturn(LocalDate.of(2026, 12, 3));

        SalaryMonthService.MonthView v = service.month(NOV);

        assertThat(v.behind()).isFalse();
        assertThat(v.lastEntry()).isNull();
    }

    /** Plain data, not a mock: rows are built inside other stubbings, where a nested mock would break Mockito. */
    private record Row(String getYm, String getCategory, BigDecimal getTotal) implements CategoryMonthTotal {}

    private static CategoryMonthTotal row(String ym, String category, long total) {
        return new Row(ym, category, BigDecimal.valueOf(total).setScale(2));
    }
}
