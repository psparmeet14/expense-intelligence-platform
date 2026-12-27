package com.xpsb.eip.plan;

import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.repository.projection.CategoryTotal;
import com.xpsb.eip.salary.SalaryService;
import com.xpsb.eip.setaside.SetAsideService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Phase 13.3 flexible money, pinned with a fixed clock (2026-12-06 → 26 days left of 31, today
 * included). The spec's worked example, all figures invented:
 * <pre>
 *  salary 1,00,000
 *  commitments  Rent 12,000 · Home 15,000 · Investment 20,000 · Utilities 2,000 · Bills 3,000 = 52,000
 *  set-asides   Phone 4,000 · Festivals 3,000                                              =  7,000
 *  flexible     1,00,000 − 52,000 − 7,000                                                  = 41,000
 *  Dec so far   Rent 12,000 · Home 15,000 · invested 20,000 · Bills 1,000 (under its 3,000)
 *               Utilities 2,600 (600 over)
 *               Eat Out 2,400 · Groceries 3,000 · Transport 1,800 · Health 1,600
 *               Shopping 9,000, of which 6,000 paid from Phone
 *  everyday     2,400 + 3,000 + 1,800 + 1,600 + (9,000 − 6,000) + 600                   = 12,400
 *  left         41,000 − 12,400 = 28,600 → per day 28,600 / 26 = 1,100
 *  Jun–Nov      Eat Out 7,500 · Groceries 6,500 · Shopping median 11,000 (Rent, Home left out)
 *  typical      25,000 → month-end 28,600 − 25,000 × 26 / 31                              = 7,632.26
 * </pre>
 */
class FlexibleMoneyServiceTest {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);
    private static final Clock DEC_6 = Clock.fixed(TODAY.atStartOfDay(IST).toInstant(), IST);
    private static final YearMonth DEC = YearMonth.of(2026, 12);
    private static final LocalDate DEC_1 = DEC.atDay(1);
    private static final List<String> MONTHS = List.of("2026-06", "2026-07", "2026-08", "2026-09", "2026-10", "2026-11", "2026-12");

    private SalaryService salary;
    private TransactionRepository txns;
    private CategoryBudgetRepository budgetRepo;
    private SetAsideService setAsides;
    private UserProfile profile;
    private FlexibleMoneyService service;

    private List<CategoryMonthTotal> decExpense;
    private List<CategoryMonthTotal> decInvested;
    private List<CategoryBudget> budgets;

    @BeforeEach
    void setUp() {
        salary = mock(SalaryService.class);
        txns = mock(TransactionRepository.class);
        budgetRepo = mock(CategoryBudgetRepository.class);
        setAsides = mock(SetAsideService.class);
        UserProfileRepository profiles = mock(UserProfileRepository.class);
        profile = mock(UserProfile.class);
        lenient().when(profile.isCommitmentsSet()).thenReturn(true);
        lenient().when(profile.getSavingsTargetPct()).thenReturn(new BigDecimal("20.00"));
        lenient().when(profiles.findById(UserProfileRepository.SINGLETON_ID)).thenReturn(Optional.of(profile));
        service = new FlexibleMoneyService(salary, txns, budgetRepo, profiles, setAsides, DEC_6);

        lenient().when(salary.salaryFor(DEC)).thenReturn(new BigDecimal("100000.00"));
        lenient().when(txns.months()).thenReturn(MONTHS);

        budgets = new ArrayList<>(List.of(
                budget("Rent", 12000), budget("Home", 15000), budget("Investment", 20000),
                budget("Utilities", 2000), budget("Bills", 3000),
                budget("Eat Out/Order", 10000), budget("Groceries", 6000), budget("Shopping & Salon", 12000),
                budget("Transport", 6000), budget("Miscellaneous", 10000)));
        lenient().when(budgetRepo.activeOn(DEC_1)).thenAnswer(i -> budgets);

        decExpense = new ArrayList<>(List.of(row("2026-12", "Rent", 12000), row("2026-12", "Home", 15000),
                row("2026-12", "Bills", 1000), row("2026-12", "Utilities", 2600),
                row("2026-12", "Eat Out/Order", 2400), row("2026-12", "Groceries", 3000),
                row("2026-12", "Transport", 1800), row("2026-12", "Health/Fitness", 1600),
                row("2026-12", "Shopping & Salon", 9000)));
        decInvested = new ArrayList<>(List.of(row("2026-12", "Investment", 20000)));
        lenient().when(txns.categoryMonthTotals("expense", "2026-12", "2026-12")).thenAnswer(i -> decExpense);
        lenient().when(txns.categoryMonthTotals("investment", "2026-12", "2026-12")).thenAnswer(i -> decInvested);
        drawn(Map.of("Shopping & Salon", 6000L));

        List<CategoryMonthTotal> window = new ArrayList<>();
        int[] shopping = {20000, 2000, 1500, 75000, 35000, 1600};
        for (int i = 0; i < 6; i++) {
            String ym = MONTHS.get(i);
            window.add(row(ym, "Shopping & Salon", shopping[i]));
            window.add(row(ym, "Eat Out/Order", 7500));
            window.add(row(ym, "Groceries", 6500));
            window.add(row(ym, "Rent", 12000));
            window.add(row(ym, "Home", 15000));
        }
        lenient().when(txns.categoryMonthTotals("expense", "2026-06", "2026-11")).thenReturn(window);
    }

    /** December's set-asides (Phone 4,000, Festivals 3,000) and what payments drew, by category. */
    private void drawn(Map<String, Long> byCategory) {
        long total = byCategory.values().stream().mapToLong(Long::longValue).sum();
        Map<String, BigDecimal> scaled = new java.util.HashMap<>();
        byCategory.forEach((c, v) -> scaled.put(c, BigDecimal.valueOf(v).setScale(2)));
        SetAsideService.MonthView view = new SetAsideService.MonthView(DEC,
                List.of(line(1L, "Phone", 4000), line(2L, "Festivals", 3000)),
                total == 0 ? List.of() : List.of(line(1L, "Phone", total)), scaled);
        when(setAsides.month(DEC)).thenReturn(view);
    }

    @Test
    void flexibleMoney_isSalaryLessCommitmentsAndSetAsides_andEverydaySpendingComesOffIt() {
        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.ready()).isTrue();
        assertThat(f.commitmentsSet()).isTrue();
        assertThat(f.commitments()).isEqualByComparingTo("52000");
        assertThat(f.commitmentItems())
                .extracting(c -> c.category(), c -> c.amount().intValue(), c -> c.paid().intValue())
                .containsExactly(tuple("Bills", 3000, 1000), tuple("Home", 15000, 15000),
                        tuple("Investment", 20000, 20000), tuple("Rent", 12000, 12000), tuple("Utilities", 2000, 2600));
        assertThat(f.setAsides()).isEqualByComparingTo("7000");
        assertThat(f.setAsideItems()).extracting(SetAsideService.Line::name).containsExactly("Phone", "Festivals");
        assertThat(f.paidFromSetAsides()).isEqualByComparingTo("6000");
        assertThat(f.flexible()).isEqualByComparingTo("41000");
        assertThat(f.everydaySpent()).isEqualByComparingTo("11800");
        assertThat(f.overCommitments()).containsExactly(over("Utilities", "600"));
        assertThat(f.flexibleLeft()).isEqualByComparingTo("28600");
        assertThat(f.daysLeft()).isEqualTo(26);
        assertThat(f.daysInMonth()).isEqualTo(31);
        assertThat(f.perDay()).isEqualByComparingTo("1100.00");
        assertThat(f.typicalEveryday()).isEqualByComparingTo("25000");
        assertThat(f.projectedLeft()).isEqualByComparingTo("7632.26");
    }

    @Test
    void payingMoreThanACommitment_takesTheDifferenceOutOfFlexibleMoney() {
        decInvested.set(0, row("2026-12", "Investment", 25000));   // an extra 5,000 into the SIP

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.everydaySpent()).isEqualByComparingTo("11800");  // an extra SIP isn't everyday spending
        assertThat(f.overCommitments()).containsExactly(over("Investment", "5000"), over("Utilities", "600"));
        assertThat(f.flexibleLeft()).isEqualByComparingTo("23600");
    }

    @Test
    void aFixedCategoryWithoutACommitment_countsAsEverydaySpending() {
        budgets.removeIf(b -> b.getCategory().equals("Utilities"));

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.commitments()).isEqualByComparingTo("50000");
        assertThat(f.flexible()).isEqualByComparingTo("43000");
        assertThat(f.everydaySpent()).isEqualByComparingTo("14400");   // all 2,600 of Utilities
        assertThat(f.overCommitments()).isEmpty();
        assertThat(f.commitmentItems()).extracting(FlexibleMoneyService.Commitment::category).doesNotContain("Utilities");
    }

    @Test
    void whatASetAsideCouldntCover_staysEverydaySpending() {
        drawn(Map.of("Shopping & Salon", 4000L));   // Phone's balance covered 4,000 of the 6,000

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.paidFromSetAsides()).isEqualByComparingTo("4000");
        assertThat(f.everydaySpent()).isEqualByComparingTo("13800");
        assertThat(f.flexibleLeft()).isEqualByComparingTo("26600");
    }

    @Test
    void behind_theSameMoneyIsSpreadOverTheDaysAfterTheLastEntry() {
        when(txns.lastEntryOnOrBefore(TODAY)).thenReturn(LocalDate.of(2026, 12, 3));

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.freshness().behind()).isTrue();
        assertThat(f.daysLeft()).isEqualTo(28);                            // 31 − 3
        assertThat(f.flexibleLeft()).isEqualByComparingTo("28600");
        assertThat(f.perDay()).isEqualByComparingTo("1021.43");             // 28,600 / 28
        assertThat(f.projectedLeft()).isEqualByComparingTo("6019.35");     // 28,600 − 25,000 × 28 / 31
    }

    @Test
    void lastEntryYesterday_isCurrent_andTodayCountsAsADayLeft() {
        when(txns.lastEntryOnOrBefore(TODAY)).thenReturn(LocalDate.of(2026, 12, 5));

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.freshness().behind()).isFalse();
        assertThat(f.freshness().behindDays()).isEqualTo(1);
        assertThat(f.daysLeft()).isEqualTo(26);
        assertThat(f.perDay()).isEqualByComparingTo("1100.00");
    }

    @Test
    void behind_withNoEntryYetThisMonth_theWholeMonthIsLeft() {
        when(txns.lastEntryOnOrBefore(TODAY)).thenReturn(LocalDate.of(2026, 11, 28));

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.freshness().behind()).isTrue();
        assertThat(f.daysLeft()).isEqualTo(31);
        assertThat(f.perDay()).isEqualByComparingTo("922.58");              // 28,600 / 31
    }

    @Test
    void overspent_flexibleLeftGoesNegative() {
        decExpense.add(row("2026-12", "Shopping & Salon", 45000));

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.flexibleLeft()).isEqualByComparingTo("-16400");
        assertThat(f.perDay()).isEqualByComparingTo("-630.77");             // −16,400 / 26
    }

    @Test
    void untilTheCommitmentsAreSet_thereIsNoFlexibleFigure() {
        when(profile.isCommitmentsSet()).thenReturn(false);

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.ready()).isFalse();
        assertThat(f.commitmentsSet()).isFalse();
        assertThat(f.flexible()).isNull();
        assertThat(f.flexibleLeft()).isNull();
        assertThat(f.perDay()).isNull();
        assertThat(f.projectedLeft()).isNull();
        assertThat(f.commitments()).isEqualByComparingTo("52000");
        assertThat(f.daysLeft()).isEqualTo(26);
    }

    @Test
    void withoutASalary_thereIsNoFlexibleFigure() {
        when(salary.salaryFor(DEC)).thenReturn(null);

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.salary()).isNull();
        assertThat(f.ready()).isFalse();
        assertThat(f.perDay()).isNull();
    }

    @Test
    void withoutHistory_thereIsNoMonthEndLine_butThePerDayStillWorks() {
        when(txns.months()).thenReturn(List.of("2026-12"));

        FlexibleMoneyService.FlexibleMonth f = service.current();

        assertThat(f.typicalEveryday()).isNull();
        assertThat(f.projectedLeft()).isNull();
        assertThat(f.perDay()).isEqualByComparingTo("1100.00");
    }

    // ------------------------------------------- past days and months (Phase 13.4 part D)

    private static FlexibleMoneyService.Over over(String category, String amount) {
        return new FlexibleMoneyService.Over(category, new BigDecimal(amount).setScale(2));
    }

    /** The plan began in {@code since}; November had the same salary, budgets and set-aside amounts. */
    private void planSince(LocalDate since) {
        YearMonth nov = YearMonth.of(2026, 11);
        when(profile.getCommitmentsSince()).thenReturn(since);
        when(salary.salaryFor(nov)).thenReturn(new BigDecimal("100000.00"));
        when(budgetRepo.activeOn(nov.atDay(1))).thenAnswer(i -> budgets);
        when(txns.categoryMonthTotals("expense", "2026-11", "2026-11")).thenReturn(List.of(
                row("2026-11", "Rent", 12000), row("2026-11", "Utilities", 2600), row("2026-11", "Groceries", 43500)));
        when(txns.categoryMonthTotals("investment", "2026-11", "2026-11")).thenReturn(List.of(row("2026-11", "Investment", 20000)));
        when(setAsides.month(nov)).thenReturn(new SetAsideService.MonthView(nov,
                List.of(line(1L, "Phone", 4000), line(2L, "Festivals", 3000)), List.of(), Map.of()));
    }

    /** What was spent in December up to a day; nothing drawn from a set-aside by then. */
    private void upTo(LocalDate day, CategoryTotal... rows) {
        when(txns.categoryTotalsBetween("expense", DEC_1, day)).thenReturn(List.of(rows));
        when(setAsides.month(DEC, day)).thenReturn(new SetAsideService.MonthView(DEC, List.of(), List.of(), Map.of()));
    }

    @Test
    void past_aFinishedMonthIsMeasuredAgainstItsOwnPlan() {
        planSince(LocalDate.of(2026, 11, 1));

        FlexibleMoneyService.PastMonth nov = service.past(YearMonth.of(2026, 11));

        assertThat(nov.flexible()).isEqualByComparingTo("41000");
        assertThat(nov.everydaySpent()).isEqualByComparingTo("43500");        // Utilities' 600 over is apart
        assertThat(nov.flexibleLeft()).isEqualByComparingTo("-3100");
        assertThat(nov.commitmentItems())
                .extracting(c -> c.category(), c -> c.paid().intValue())
                .containsExactly(tuple("Bills", 0), tuple("Home", 0), tuple("Investment", 20000), tuple("Rent", 12000),
                        tuple("Utilities", 2600));
    }

    @Test
    void past_aMonthBeforeThePlanBegan_hasNoFlexibleFigure() {
        planSince(DEC_1);

        FlexibleMoneyService.PastMonth nov = service.past(YearMonth.of(2026, 11));

        assertThat(nov.flexible()).isNull();
        assertThat(nov.flexibleLeft()).isNull();
        assertThat(nov.commitmentItems()).isEmpty();
    }

    @Test
    void between_theWholeMonth_isWhatHomeCounts() {
        FlexibleMoneyService.Outgo all = service.between(DEC_1, DEC.atEndOfMonth());

        assertThat(all.everyday().values().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(service.current().everydaySpent());
        assertThat(all.overs()).isEqualTo(service.current().overCommitments());
        assertThat(all.everyday()).doesNotContainKeys("Rent", "Utilities");
        assertThat(all.everyday().get("Shopping & Salon")).isEqualByComparingTo("3000");  // 6,000 came from Phone
    }

    @Test
    void between_aCommitmentPaidInParts_countsOnlyOnceItsExceeded() {
        upTo(LocalDate.of(2026, 12, 2), total("Bills", 1000), total("Groceries", 700));
        upTo(LocalDate.of(2026, 12, 5), total("Bills", 3500), total("Groceries", 1900));

        FlexibleMoneyService.Outgo days = service.between(LocalDate.of(2026, 12, 3), LocalDate.of(2026, 12, 5));

        assertThat(days.overs()).containsExactly(over("Bills", "500"));        // 3,500 against 3,000
        assertThat(days.everyday()).containsOnlyKeys("Groceries");
        assertThat(days.everyday().get("Groceries")).isEqualByComparingTo("1200");
    }

    @Test
    void allowedBetween_isEachDaysShareOfItsOwnMonth() {
        planSince(LocalDate.of(2026, 11, 1));

        // Two days of November and five of December: 41,000 × 2/30 + 41,000 × 5/31.
        assertThat(service.allowedBetween(LocalDate.of(2026, 11, 29), LocalDate.of(2026, 12, 5)))
                .isEqualByComparingTo("9346.23");
        assertThat(service.allowedBetween(DEC_1, DEC.atEndOfMonth())).isEqualByComparingTo("41000");
    }

    @Test
    void allowedBetween_withADayBeforeThePlan_isUnknown() {
        planSince(DEC_1);

        assertThat(service.allowedBetween(LocalDate.of(2026, 11, 30), LocalDate.of(2026, 12, 6))).isNull();
        assertThat(service.allowedBetween(DEC_1, LocalDate.of(2026, 12, 7))).isEqualByComparingTo("9258.06");
    }

    @Test
    void plan_summarisesTheMonth_andWarnsWhenEverydayBudgetsDontFit() {
        FlexibleMoneyService.PlanSummary p = service.plan();

        assertThat(p.salary()).isEqualByComparingTo("100000");
        assertThat(p.commitmentsSet()).isTrue();
        assertThat(p.commitments()).isEqualByComparingTo("52000");
        assertThat(p.setAsides()).isEqualByComparingTo("7000");
        assertThat(p.flexible()).isEqualByComparingTo("41000");
        assertThat(p.flexiblePerDay()).isEqualByComparingTo("1322.58");     // 41,000 / 31
        assertThat(p.keeps()).isEqualByComparingTo("27000");                // Investment 20,000 + set-asides 7,000
        assertThat(p.keepsPct()).isEqualByComparingTo("27.0");
        assertThat(p.savingsTargetPct()).isEqualByComparingTo("20");
        assertThat(p.everydayBudgets()).isEqualByComparingTo("44000");
        assertThat(p.everydayOver()).isEqualByComparingTo("3000");
    }

    @Test
    void plan_withEverydayBudgetsThatFit_andWithoutASalary() {
        budgets.removeIf(b -> b.getCategory().equals("Miscellaneous"));
        assertThat(service.plan().everydayOver()).isNull();                 // 34,000 fits in 41,000

        when(salary.salaryFor(DEC)).thenReturn(null);
        FlexibleMoneyService.PlanSummary p = service.plan();
        assertThat(p.flexible()).isNull();
        assertThat(p.keepsPct()).isNull();
        assertThat(p.keeps()).isEqualByComparingTo("27000");
    }

    @Test
    void plan_untilTheCommitmentsAreSet_hasNoFlexibleFigure() {
        // Review fix: before the commitments were saved, the plan still worked out flexible money
        // from whatever fixed budgets existed (rent missing) — the same rule as current() now.
        when(profile.isCommitmentsSet()).thenReturn(false);

        FlexibleMoneyService.PlanSummary p = service.plan();

        assertThat(p.commitmentsSet()).isFalse();
        assertThat(p.salary()).isEqualByComparingTo("100000");
        assertThat(p.flexible()).isNull();
        assertThat(p.flexiblePerDay()).isNull();
        assertThat(p.keeps()).isNull();
        assertThat(p.keepsPct()).isNull();
        assertThat(p.everydayOver()).isNull();
        assertThat(p.everydayBudgets()).isEqualByComparingTo("44000");
    }

    private static CategoryBudget budget(String category, long amount) {
        return new CategoryBudget(category, LocalDate.of(2026, 1, 1), BigDecimal.valueOf(amount).setScale(2));
    }

    private static SetAsideService.Line line(long id, String name, long amount) {
        return new SetAsideService.Line(id, name, BigDecimal.valueOf(amount).setScale(2));
    }

    /** Plain data, not a mock: rows are built inside other stubbings, where a nested mock would break Mockito. */
    private record Row(String getYm, String getCategory, BigDecimal getTotal) implements CategoryMonthTotal {}

    private record DayTotal(String getCategory, BigDecimal getTotal, long getTxnCount) implements CategoryTotal {}

    private static CategoryTotal total(String category, long total) {
        return new DayTotal(category, BigDecimal.valueOf(total).setScale(2), 1);
    }

    private static CategoryMonthTotal row(String ym, String category, long total) {
        return new Row(ym, category, BigDecimal.valueOf(total).setScale(2));
    }
}
