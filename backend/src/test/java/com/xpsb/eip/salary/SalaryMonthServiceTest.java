package com.xpsb.eip.salary;

import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.service.model.Freshness;
import com.xpsb.eip.setaside.SetAsideService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The salary card's month figures (Phase 12; kept from 13.1). The current month's spending
 * figures come from {@link FlexibleMoneyService} (Phase 13.3; pinned in FlexibleMoneyServiceTest)
 * and are passed through as they are. Fixed clock 2026-12-06; salary ₹1,00,000; all figures
 * invented.
 * <pre>
 *  Dec so far   spent 44,500 · invested 20,000 → left 35,500, kept 55,500 (55.5%)
 *  Nov          spent 50,000 · invested 18,000 → left 32,000, kept 50,000 (50.0%),
 *               ₹6,000 of it paid from the Phone set-aside
 * </pre>
 */
class SalaryMonthServiceTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final Clock DEC_6 = Clock.fixed(LocalDate.of(2026, 12, 6).atStartOfDay(IST).toInstant(), IST);
    private static final YearMonth DEC = YearMonth.of(2026, 12);
    private static final YearMonth NOV = YearMonth.of(2026, 11);

    private SalaryService salary;
    private TransactionRepository txns;
    private FlexibleMoneyService flexibleMoney;
    private SetAsideService setAsides;
    private SalaryMonthService service;

    private static final FlexibleMoneyService.FlexibleMonth FLEX = new FlexibleMoneyService.FlexibleMonth(DEC,
            new BigDecimal("100000.00"), true, new BigDecimal("52000.00"),
            List.of(new FlexibleMoneyService.Commitment("Rent", new BigDecimal("12000.00"), new BigDecimal("12000.00"))),
            new BigDecimal("7000.00"), List.of(line(1L, "Phone", 4000), line(2L, "Festivals", 3000)),
            new BigDecimal("6000.00"), List.of(line(1L, "Phone", 6000)),
            new BigDecimal("41000.00"), new BigDecimal("11800.00"),
            List.of(new FlexibleMoneyService.Over("Utilities", new BigDecimal("600.00"))), new BigDecimal("28600.00"),
            28, 31, new BigDecimal("1021.43"), new BigDecimal("25000.00"), new BigDecimal("6019.35"),
            Freshness.of(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 3)));

    @BeforeEach
    void setUp() {
        salary = mock(SalaryService.class);
        txns = mock(TransactionRepository.class);
        flexibleMoney = mock(FlexibleMoneyService.class);
        setAsides = mock(SetAsideService.class);
        UserProfileRepository profiles = mock(UserProfileRepository.class);
        UserProfile profile = mock(UserProfile.class);
        lenient().when(profile.getSavingsTargetPct()).thenReturn(new BigDecimal("20.00"));
        lenient().when(profiles.findById(UserProfileRepository.SINGLETON_ID)).thenReturn(Optional.of(profile));
        service = new SalaryMonthService(salary, txns, profiles, flexibleMoney, setAsides, DEC_6);

        lenient().when(salary.salaryFor(DEC)).thenReturn(new BigDecimal("100000.00"));
        lenient().when(salary.salaryFor(NOV)).thenReturn(new BigDecimal("100000.00"));
        lenient().when(flexibleMoney.current()).thenReturn(FLEX);
        SetAsideService.MonthView decDrawn = new SetAsideService.MonthView(DEC, List.of(), List.of(), Map.of());
        SetAsideService.MonthView novDrawn = new SetAsideService.MonthView(NOV, List.of(),
                List.of(line(1L, "Phone", 6000)), Map.of("Shopping & Salon", new BigDecimal("6000.00")));
        lenient().when(setAsides.month(DEC)).thenReturn(decDrawn);
        lenient().when(setAsides.month(NOV)).thenReturn(novDrawn);

        expense("2026-12", row("2026-12", "Home", 29000), row("2026-12", "Rent", 13000),
                row("2026-12", "Eat Out/Order", 1500), row("2026-12", "Transport", 1000));
        invested("2026-12", 20000);
        expense("2026-11", row("2026-11", "Home", 29000), row("2026-11", "Rent", 14000), row("2026-11", "Eat Out/Order", 7000));
        invested("2026-11", 18000);
    }

    @Test
    void currentMonth_leftAndKept_withTheFlexibleFiguresPassedThrough() {
        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.current()).isTrue();
        assertThat(v.spent()).isEqualByComparingTo("44500");
        assertThat(v.invested()).isEqualByComparingTo("20000");
        assertThat(v.left()).isEqualByComparingTo("35500");
        assertThat(v.kept()).isEqualByComparingTo("55500");    // salary − spent: invested + left
        assertThat(v.keptPct()).isEqualByComparingTo("55.5");
        assertThat(v.savingsTargetPct()).isEqualByComparingTo("20");
        assertThat(v.commitmentsSet()).isTrue();
        assertThat(v.commitments()).isEqualByComparingTo("52000");
        assertThat(v.commitmentItems()).hasSize(1);
        assertThat(v.setAsides()).isEqualByComparingTo("7000");
        assertThat(v.setAsideItems()).hasSize(2);
        assertThat(v.paidFromSetAsides()).isEqualByComparingTo("6000");
        assertThat(v.flexible()).isEqualByComparingTo("41000");
        assertThat(v.everydaySpent()).isEqualByComparingTo("11800");
        assertThat(v.overCommitments()).isEqualTo(FLEX.overCommitments());
        assertThat(v.flexibleLeft()).isEqualByComparingTo("28600");
        assertThat(v.daysLeft()).isEqualTo(28);
        assertThat(v.daysInMonth()).isEqualTo(31);
        assertThat(v.perDay()).isEqualByComparingTo("1021.43");
        assertThat(v.typicalMonth()).isEqualByComparingTo("25000");
        assertThat(v.projectedLeft()).isEqualByComparingTo("6019.35");
        assertThat(v.lastEntry()).isEqualTo(LocalDate.of(2026, 12, 3));
        assertThat(v.behindDays()).isEqualTo(3);
        assertThat(v.behind()).isTrue();
    }

    @Test
    void pastMonth_reportsWhatWasKept_andWhatSetAsidesPaid_withoutCurrentMonthFields() {
        SalaryMonthService.MonthView v = service.month(NOV);

        assertThat(v.current()).isFalse();
        assertThat(v.left()).isEqualByComparingTo("32000");   // 100,000 − 50,000 − 18,000
        assertThat(v.kept()).isEqualByComparingTo("50000");   // investments count as kept
        assertThat(v.keptPct()).isEqualByComparingTo("50.0");
        assertThat(v.paidFromSetAsides()).isEqualByComparingTo("6000");
        assertThat(v.paidFromItems()).extracting(SetAsideService.Line::name).containsExactly("Phone");
        assertThat(v.daysLeft()).isNull();
        assertThat(v.commitmentsSet()).isNull();
        assertThat(v.flexibleLeft()).isNull();
        assertThat(v.perDay()).isNull();
        assertThat(v.projectedLeft()).isNull();
        assertThat(v.behind()).isFalse();
        assertThat(v.lastEntry()).isNull();
        verify(flexibleMoney, never()).current();
    }

    @Test
    void pastMonth_investedMoreThanWasLeft_stillKeptTheDifference() {
        expense("2026-11", row("2026-11", "Shopping & Salon", 92000));
        invested("2026-11", 15000);

        SalaryMonthService.MonthView v = service.month(NOV);

        assertThat(v.left()).isEqualByComparingTo("-7000");   // 100,000 − 92,000 − 15,000
        assertThat(v.kept()).isEqualByComparingTo("8000");
        assertThat(v.keptPct()).isEqualByComparingTo("8.0");
    }

    @Test
    void pastMonth_spentMoreThanTheSalary_keptIsNegative() {
        expense("2026-11", row("2026-11", "Shopping & Salon", 105000));
        when(txns.categoryMonthTotals("investment", "2026-11", "2026-11")).thenReturn(List.of());

        SalaryMonthService.MonthView v = service.month(NOV);

        assertThat(v.kept()).isEqualByComparingTo("-5000");
        assertThat(v.keptPct()).isEqualByComparingTo("-5.0");
    }

    @Test
    void noSalary_stillReportsSpending_butNoSalaryOrFlexibleFigures() {
        when(salary.salaryFor(DEC)).thenReturn(null);

        SalaryMonthService.MonthView v = service.month(DEC);

        assertThat(v.salary()).isNull();
        assertThat(v.left()).isNull();
        assertThat(v.kept()).isNull();
        assertThat(v.flexibleLeft()).isNull();
        assertThat(v.perDay()).isNull();
        assertThat(v.spent()).isEqualByComparingTo("44500");
    }

    private void expense(String ym, CategoryMonthTotal... rows) {
        when(txns.categoryMonthTotals("expense", ym, ym)).thenReturn(List.of(rows));
    }

    private void invested(String ym, long amount) {
        CategoryMonthTotal r = row(ym, "Investment", amount);
        when(txns.categoryMonthTotals("investment", ym, ym)).thenReturn(List.of(r));
    }

    private static SetAsideService.Line line(long id, String name, long amount) {
        return new SetAsideService.Line(id, name, BigDecimal.valueOf(amount).setScale(2));
    }

    /** Plain data, not a mock: rows are built inside other stubbings, where a nested mock would break Mockito. */
    private record Row(String getYm, String getCategory, BigDecimal getTotal) implements CategoryMonthTotal {}

    private static CategoryMonthTotal row(String ym, String category, long total) {
        return new Row(ym, category, BigDecimal.valueOf(total).setScale(2));
    }
}
