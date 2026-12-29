package com.xpsb.eip.advisor;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.repository.projection.CategorySubMonthTotal;
import com.xpsb.eip.repository.projection.MonthTotal;
import com.xpsb.eip.service.model.ProjectionMeta;
import com.xpsb.eip.salary.SalaryService;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.service.model.CategoryAverages;
import com.xpsb.eip.setaside.SetAsideService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit tests for the affordability bands + savings health. All collaborators are mocked so
 * the exact numbers are pinned; a fixed clock (2026-07-15) makes "trailing months" and
 * "current month" deterministic. Savings health: income ₹100,000 · savings target 20% ·
 * essential avg ₹30k.
 *
 * <p>Affordability (Phase 13.3) reads flexible money: salary ₹1,00,000 − commitments ₹52,000 −
 * set-asides ₹7,000 = ₹41,000 flexible; ₹12,400 spent → room ₹28,600, 17 days left.
 * stretchShare default 0.5 → the STRETCH threshold is ₹14,300. Set-aside balances: Phone ₹60,000,
 * Festivals ₹9,000, Trip ₹52,000. All invented.
 */
class AdvisorServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-07-15T00:00:00Z"), ZoneOffset.UTC);
    private SummaryService summary;
    private TransactionRepository txns;
    private UserProfileRepository profiles;
    private SalaryService salary;
    private NatureClassifier nature;
    private UserProfile profile;
    private FlexibleMoneyService flexibleMoney;
    private SetAsideService setAsides;
    private AdvisorService advisor;

    private static final FlexibleMoneyService.FlexibleMonth FLEX = flexMonth(true, new BigDecimal("100000.00"));

    @BeforeEach
    void setUp() {
        summary = mock(SummaryService.class);
        txns = mock(TransactionRepository.class);
        profiles = mock(UserProfileRepository.class);
        salary = mock(SalaryService.class);
        nature = mock(NatureClassifier.class);
        profile = mock(UserProfile.class);
        flexibleMoney = mock(FlexibleMoneyService.class);
        setAsides = mock(SetAsideService.class);
        advisor = new AdvisorService(summary, txns, profiles, salary, nature, new AdvisorProps(), flexibleMoney, setAsides, clock);
        lenient().when(flexibleMoney.current()).thenReturn(FLEX);
        SetAsideService.Overview overview = new SetAsideService.Overview(YearMonth.of(2026, 7), List.of(
                setAside(3L, "Phone", 60_000), setAside(4L, "Festivals", 9_000), setAside(5L, "Trip", 52_000)),
                bd(7_000), null);
        lenient().when(setAsides.overview()).thenReturn(overview);

        lenient().when(profiles.findById(UserProfileRepository.SINGLETON_ID)).thenReturn(Optional.of(profile));
        lenient().when(profile.getSavingsTargetPct()).thenReturn(bd(20));
        lenient().when(salary.salaryFor(YearMonth.of(2026, 7))).thenReturn(bd(100_000));   // Phase 12: salary table
        lenient().when(profile.getBirthYear()).thenReturn(1994);   // age 32
        lenient().when(profile.getLiquidSavings()).thenReturn(null);

        // 7 months of data; 2026-07 is the current (partial) month, so 01..06 are complete.
        lenient().when(summary.months()).thenReturn(List.of(
                "2026-01", "2026-02", "2026-03", "2026-04", "2026-05", "2026-06", "2026-07"));

        // Trailing 6 complete months: Groceries essential ₹180k (avg 30k), Eat Out discretionary ₹60k.
        lenient().when(txns.expenseByNatureInRange("2026-01", "2026-06")).thenReturn(List.of(
                csm("2026-06", "Groceries", "", 180_000),
                csm("2026-06", "Eat Out/Order", "", 60_000)));
        // This (current) month's discretionary spend so far: ₹5k.
        lenient().when(txns.expenseByNatureInRange("2026-07", "2026-07")).thenReturn(List.of(
                csm("2026-07", "Eat Out/Order", "", 5_000)));
        lenient().when(nature.isEssential(eq("Groceries"), any())).thenReturn(true);
        lenient().when(nature.isEssential(eq("Eat Out/Order"), any())).thenReturn(false);

        lenient().when(summary.budgetVsActual(any())).thenReturn(List.of());
        lenient().when(txns.categoryMonthTotals(any(), any(), any())).thenReturn(List.of());
    }

    // --- affordability bands (Phase 13.3: on flexible money) -------------------

    @Test
    void comfortable_carriesTheFlexibleFigures_andThePerDayAfterIt() {
        AffordabilityVerdict v = advisor.affordability(bd(8_000), null);
        assertThat(v.band()).isEqualTo(Band.COMFORTABLE);
        assertThat(v.salary()).isEqualByComparingTo(bd(100_000));
        assertThat(v.commitments()).isEqualByComparingTo(bd(52_000));
        assertThat(v.setAsides()).isEqualByComparingTo(bd(7_000));
        assertThat(v.flexible()).isEqualByComparingTo(bd(41_000));
        assertThat(v.everydaySpent()).isEqualByComparingTo(bd(11_800));
        assertThat(v.overCommitments()).extracting(FlexibleMoneyService.Over::category).containsExactly("Utilities");
        assertThat(v.roomBefore()).isEqualByComparingTo(bd(28_600));
        assertThat(v.roomAfter()).isEqualByComparingTo(bd(20_600));
        assertThat(v.daysLeft()).isEqualTo(17);
        assertThat(v.perDayAfter()).isEqualByComparingTo("1211.76");   // 20,600 / 17
        assertThat(v.setAside()).isNull();
        assertThat(v.fromSetAside()).isEqualByComparingTo("0");
        assertThat(v.couldCover()).isNull();
        assertThat(v.note()).startsWith("Comfortable — this fits within what's left to spend this month.");
        assertThat(v.note()).doesNotContain("₹");   // shown while salary figures are hidden
    }

    @Test
    void stretchThreshold_boundary_isExclusive() {
        // Exactly half the room (₹14,300) is still COMFORTABLE; one rupee more is a STRETCH.
        assertThat(advisor.affordability(bd(14_300), null).band()).isEqualTo(Band.COMFORTABLE);
        assertThat(advisor.affordability(bd(14_301), null).band()).isEqualTo(Band.STRETCH);
    }

    @Test
    void postpone_boundary_atRoom() {
        // Exactly at the room is affordable (STRETCH, since it eats most of it); one over is POSTPONE.
        assertThat(advisor.affordability(bd(28_600), null).band()).isEqualTo(Band.STRETCH);
        assertThat(advisor.affordability(bd(28_601), null).band()).isEqualTo(Band.POSTPONE);
    }

    @Test
    void postpone_saysItFitsFromThe1st_whenAFreshMonthsFlexibleMoneyCovers() {
        AffordabilityVerdict fits = advisor.affordability(bd(41_000), null);   // == flexible money
        assertThat(fits.band()).isEqualTo(Band.POSTPONE);
        assertThat(fits.affordableNextMonth()).isTrue();
        assertThat(fits.note()).contains("fits from the 1st");

        AffordabilityVerdict tooBig = advisor.affordability(bd(41_001), null);
        assertThat(tooBig.band()).isEqualTo(Band.POSTPONE);
        assertThat(tooBig.affordableNextMonth()).isFalse();
    }

    @Test
    void stretch_whenPurchaseBreachesCategoryCapEvenIfRoomAllows() {
        when(summary.budgetVsActual(YearMonth.of(2026, 7))).thenReturn(List.of(
                capItem("Eat Out/Order", 8_000, 5_000)));   // category room ₹3,000
        AffordabilityVerdict v = advisor.affordability(bd(4_000), "Eat Out/Order");
        assertThat(v.band()).isEqualTo(Band.STRETCH);
        assertThat(v.categoryRoom()).isEqualByComparingTo(bd(3_000));
        assertThat(v.note()).contains("pushes Eat Out/Order past its budget");
    }

    @Test
    void comfortable_withinCategoryCapAndRoom() {
        when(summary.budgetVsActual(YearMonth.of(2026, 7))).thenReturn(List.of(
                capItem("Eat Out/Order", 8_000, 5_000)));
        assertThat(advisor.affordability(bd(2_000), "Eat Out/Order").band()).isEqualTo(Band.COMFORTABLE);
    }

    @Test
    void aSetAsideThatCoversIt_isComfortable_andLeavesTheRoomAlone() {
        AffordabilityVerdict v = advisor.affordability(bd(55_000), "Shopping & Salon", 3L);
        assertThat(v.band()).isEqualTo(Band.COMFORTABLE);
        assertThat(v.setAside().name()).isEqualTo("Phone");
        assertThat(v.setAside().balance()).isEqualByComparingTo(bd(60_000));
        assertThat(v.fromSetAside()).isEqualByComparingTo(bd(55_000));
        assertThat(v.rest()).isEqualByComparingTo("0");
        assertThat(v.coveredBySetAside()).isTrue();
        assertThat(v.roomAfter()).isEqualByComparingTo(bd(28_600));
        assertThat(v.note()).startsWith("Comfortable — your Phone set-aside covers it.");
    }

    @Test
    void aSetAsideThatCoversPart_leavesTheRestToTheRoom() {
        AffordabilityVerdict v = advisor.affordability(bd(31_000), null, 4L);   // Festivals: 9,000
        assertThat(v.fromSetAside()).isEqualByComparingTo(bd(9_000));
        assertThat(v.rest()).isEqualByComparingTo(bd(22_000));                 // the server's figure, not the client's
        assertThat(v.coveredBySetAside()).isFalse();
        assertThat(v.roomAfter()).isEqualByComparingTo(bd(6_600));             // 28,600 − 22,000
        assertThat(v.band()).isEqualTo(Band.STRETCH);                           // 22,000 > half the room
    }

    @Test
    void tooLittleRoom_namesTheSmallestSetAsideThatWouldCoverIt() {
        AffordabilityVerdict v = advisor.affordability(bd(50_000), null);
        assertThat(v.band()).isEqualTo(Band.POSTPONE);
        assertThat(v.couldCover().name()).isEqualTo("Trip");                    // 52,000: smallest that covers 50,000
        assertThat(v.note()).contains("Your Trip set-aside could cover it.");

        assertThat(advisor.affordability(bd(70_000), null).couldCover()).isNull();
    }

    @Test
    void anUnknownSetAside_isRejected() {
        try {
            advisor.affordability(bd(1_000), null, 99L);
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertThat(expected.getMessage()).contains("99");
        }
    }

    @Test
    void setAsideNamed_ignoresCase_andListsTheNamesWhenUnknown() {
        assertThat(advisor.setAsideIdNamed(" phone ")).isEqualTo(3L);
        try {
            advisor.setAsideIdNamed("Car");
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertThat(expected.getMessage()).contains("Car").contains("Phone").contains("Festivals");
        }
    }

    @Test
    void unknownCategory_rejected() {
        assertThatThrownByAffordability("Groggeries");
    }

    // --- not set up yet ----------------------------------------------------------

    @Test
    void profileIncomplete_untilTheCommitmentsAreSet() {
        when(flexibleMoney.current()).thenReturn(flexMonth(false, new BigDecimal("100000.00")));
        AffordabilityVerdict v = advisor.affordability(bd(10_000), null);
        assertThat(v.band()).isEqualTo(Band.PROFILE_INCOMPLETE);
        assertThat(v.note()).contains("monthly commitments");
        assertThat(v.roomBefore()).isNull();
    }

    @Test
    void profileIncomplete_withoutASalary() {
        when(flexibleMoney.current()).thenReturn(flexMonth(true, null));
        AffordabilityVerdict v = advisor.affordability(bd(10_000), null);
        assertThat(v.band()).isEqualTo(Band.PROFILE_INCOMPLETE);
        assertThat(v.note()).contains("salary");
    }

    // --- savings health --------------------------------------------------------

    @Test
    void savingsHealth_computesRateAndBracket() {
        // avg monthly expense over 6 complete months = (180k + 60k)/6 = 40k → rate (100-40)/100 = 60%.
        SavingsHealth h = advisor.savingsHealth();
        assertThat(h.profileComplete()).isTrue();
        assertThat(h.avgMonthlyExpense()).isEqualByComparingTo(bd(40_000));
        assertThat(h.actualSavingsRatePct()).isEqualByComparingTo(new BigDecimal("60.0"));
        assertThat(h.targetSavingsRatePct()).isEqualByComparingTo(bd(20));
        assertThat(h.age()).isEqualTo(32);
        assertThat(h.ageBracket()).contains("30s");
        assertThat(h.benchmarkRatePct()).isEqualByComparingTo(bd(20));
        assertThat(h.note()).containsIgnoringCase("not professional");
    }

    @Test
    void savingsHealth_usesEachMonthsOwnSalary_keptOverSalary() {
        // Phase 13.1: Σ(salary − spent) ÷ Σ salary. A raise mid-window (95k Jan–Mar, 100k
        // Apr–Jun) with ₹40k spent every month → kept 3×55k + 3×60k = 345k of 585k = 59.0%,
        // not 60% (today's salary applied to every month).
        for (int m = 1; m <= 6; m++) {
            lenient().when(salary.salaryFor(YearMonth.of(2026, m))).thenReturn(bd(m <= 3 ? 95_000 : 100_000));
        }
        when(txns.categoryMonthTotals("expense", "2026-01", "2026-06")).thenReturn(List.of(
                cmt("2026-01", 40_000), cmt("2026-02", 40_000), cmt("2026-03", 40_000),
                cmt("2026-04", 40_000), cmt("2026-05", 40_000), cmt("2026-06", 40_000)));

        SavingsHealth h = advisor.savingsHealth();

        assertThat(h.profileComplete()).isTrue();
        assertThat(h.actualSavingsRatePct()).isEqualByComparingTo(new BigDecimal("59.0"));
    }

    @Test
    void savingsGapInsight_saysKeptOverTheWindow_investmentsIncluded() {
        when(profile.getSavingsTargetPct()).thenReturn(bd(70));
        for (int m = 1; m <= 6; m++) {
            lenient().when(salary.salaryFor(YearMonth.of(2026, m))).thenReturn(bd(m <= 3 ? 95_000 : 100_000));
        }
        when(txns.categoryMonthTotals("expense", "2026-01", "2026-06")).thenReturn(List.of(
                cmt("2026-01", 40_000), cmt("2026-02", 40_000), cmt("2026-03", 40_000),
                cmt("2026-04", 40_000), cmt("2026-05", 40_000), cmt("2026-06", 40_000)));

        when(summary.categoryAverages()).thenReturn(new CategoryAverages(null, null, null, List.of(), null));

        Insight gap = advisor.monthlyInsights(null).stream()
                .filter(i -> i.type().equals("SAVINGS_GAP")).findFirst().orElseThrow();

        assertThat(gap.title()).isEqualTo(
                "Over the last 6 months you kept 59% of your salary (investments included); your target is 70%.");
    }

    // --- review fixes: figures and wording agree --------------------------------

    @Test
    void savingsHealth_countsOnlyMonthsWithASalary_andReportsTheFiguresItUsed() {
        // Salary on record for May and June only; ₹60k spent every month. The rate covers those
        // two months — (40k + 40k) ÷ 200k = 40.0% — and says so, with the average salary and
        // spend it was built from (so the Ask tool's figures reconcile: 1 − 60k/100k = 40%).
        lenient().when(salary.salaryFor(YearMonth.of(2026, 5))).thenReturn(bd(100_000));
        lenient().when(salary.salaryFor(YearMonth.of(2026, 6))).thenReturn(bd(100_000));
        when(txns.categoryMonthTotals("expense", "2026-01", "2026-06")).thenReturn(List.of(
                cmt("2026-01", 60_000), cmt("2026-02", 60_000), cmt("2026-03", 60_000),
                cmt("2026-04", 60_000), cmt("2026-05", 60_000), cmt("2026-06", 60_000)));

        SavingsHealth h = advisor.savingsHealth();

        assertThat(h.actualSavingsRatePct()).isEqualByComparingTo(new BigDecimal("40.0"));
        assertThat(h.windowMonths()).isEqualTo(2);
        assertThat(h.incomeUsed()).isEqualByComparingTo(bd(100_000));
        assertThat(h.avgMonthlyExpense()).isEqualByComparingTo(bd(60_000));
    }

    @Test
    void savingsHealth_fallbackWithoutMonthlySalaries_claimsNoWindow() {
        // No complete month has a salary: today's income against the average month (60%). That
        // isn't "the last 6 months", so the window is left out — label and insight alike.
        when(profile.getSavingsTargetPct()).thenReturn(bd(70));
        when(summary.categoryAverages()).thenReturn(new CategoryAverages(null, null, null, List.of(), null));

        SavingsHealth h = advisor.savingsHealth();
        Insight gap = advisor.monthlyInsights(null).stream()
                .filter(i -> i.type().equals("SAVINGS_GAP")).findFirst().orElseThrow();

        assertThat(h.windowMonths()).isNull();
        assertThat(gap.title()).isEqualTo(
                "You keep about 60% of your salary (investments included); your target is 70%.");
    }

    @Test
    void savingsGapInsight_keepsTheDecimal_soItNeverReadsAsMeetingTheTarget() {
        // 19.6% kept against a 20% target: shown as 19.6% (as on the Advisor tile), never
        // "you kept 20%… your target is 20%".
        for (int m = 1; m <= 6; m++) {
            lenient().when(salary.salaryFor(YearMonth.of(2026, m))).thenReturn(bd(100_000));
        }
        when(txns.categoryMonthTotals("expense", "2026-01", "2026-06")).thenReturn(List.of(
                cmt("2026-01", 80_400), cmt("2026-02", 80_400), cmt("2026-03", 80_400),
                cmt("2026-04", 80_400), cmt("2026-05", 80_400), cmt("2026-06", 80_400)));
        when(summary.categoryAverages()).thenReturn(new CategoryAverages(null, null, null, List.of(), null));

        Insight gap = advisor.monthlyInsights(null).stream()
                .filter(i -> i.type().equals("SAVINGS_GAP")).findFirst().orElseThrow();

        assertThat(gap.title()).isEqualTo(
                "Over the last 6 months you kept 19.6% of your salary (investments included); your target is 20%.");
    }

    @Test
    void budgetBreachInsight_roundsThePaceUp_soItStaysAboveTheBudget() {
        // On pace for ₹9,000.40 against a ₹9,000 budget: "on pace for ₹9,001", never "₹9,000".
        when(summary.projectionMeta(any())).thenReturn(new ProjectionMeta(true, 15, 31));
        when(summary.budgetVsActual(any())).thenReturn(List.of(new BudgetVsActualItem("Eat Out/Order",
                bd(9_000), new BigDecimal("4355.03"), new BigDecimal("4644.97"), BigDecimal.ZERO, GoalType.CAP,
                BudgetStatus.UNDER, new BigDecimal("9000.40"), BigDecimal.ZERO, BudgetStatus.OVER)));
        when(summary.categoryAverages()).thenReturn(new CategoryAverages(null, null, null, List.of(), null));

        Insight breach = advisor.monthlyInsights(null).stream()
                .filter(i -> i.type().equals("BUDGET_BREACH")).findFirst().orElseThrow();

        assertThat(breach.title()).isEqualTo(
                "Eat Out/Order is heading over its ₹9,000 budget (₹4,355.03 so far, on pace for ₹9,001)");
    }

    @Test
    void aBudgetAlreadyOver_isSaidToBeOver_andByHowMuch() {
        // Phase 14: ₹7,450 of ₹7,000 on day 25 read "is heading over".
        when(summary.projectionMeta(any())).thenReturn(new ProjectionMeta(true, 25, 31));
        when(summary.budgetVsActual(any())).thenReturn(List.of(new BudgetVsActualItem("Groceries",
                bd(7_000), bd(7_450), bd(-450), BigDecimal.ZERO, GoalType.CAP,
                BudgetStatus.OVER, bd(9_238), BigDecimal.ZERO, BudgetStatus.OVER)));
        when(summary.categoryAverages()).thenReturn(new CategoryAverages(null, null, null, List.of(), null));

        Insight breach = advisor.monthlyInsights(null).stream()
                .filter(i -> i.type().equals("BUDGET_BREACH")).findFirst().orElseThrow();

        assertThat(breach.title()).isEqualTo(
                "Groceries is over its ₹7,000 budget by ₹450 (₹7,450 so far, on pace for ₹9,238)");
    }

    @Test
    void amountsInAlerts_areGroupedTheIndianWay() {
        // Phase 14: they read ₹235000.
        when(summary.projectionMeta(any())).thenReturn(new ProjectionMeta(false, 31, 31));
        when(summary.budgetVsActual(any())).thenReturn(List.of(new BudgetVsActualItem("Shopping & Salon",
                bd(110_000), bd(235_000), bd(-125_000), BigDecimal.ZERO, GoalType.CAP,
                BudgetStatus.OVER, bd(235_000), BigDecimal.ZERO, BudgetStatus.OVER)));
        when(summary.categoryAverages()).thenReturn(new CategoryAverages(null, null, null, List.of(), null));

        Insight breach = advisor.monthlyInsights(YearMonth.of(2026, 6)).stream()
                .filter(i -> i.type().equals("BUDGET_BREACH")).findFirst().orElseThrow();

        assertThat(breach.title()).isEqualTo(
                "Shopping & Salon went over its ₹1,10,000 budget by ₹1,25,000 (₹2,35,000 in all)");
    }

    @Test
    void aFixedCategoryOverItsBudget_isOverItsCommitment() {
        // Phase 13.3: the five fixed categories' budgets are commitments, and say so.
        when(summary.projectionMeta(any())).thenReturn(new ProjectionMeta(false, 31, 31));
        when(summary.budgetVsActual(any())).thenReturn(List.of(new BudgetVsActualItem("Utilities",
                bd(2_000), bd(2_600), bd(-600), BigDecimal.ZERO, GoalType.CAP,
                BudgetStatus.OVER, bd(2_600), BigDecimal.ZERO, BudgetStatus.OVER)));
        when(summary.categoryAverages()).thenReturn(new CategoryAverages(null, null, null, List.of(), null));

        Insight breach = advisor.monthlyInsights(YearMonth.of(2026, 6)).stream()
                .filter(i -> i.type().equals("BUDGET_BREACH")).findFirst().orElseThrow();

        assertThat(breach.title()).isEqualTo("Utilities went over its ₹2,000 commitment by ₹600 (₹2,600 in all)");
    }

    @Test
    void driftInsight_namesTheTwelveMonthAverage_inWholeRupees() {
        // "typical" now means one thing (the Budgets page's typical month); this baseline is the
        // 12-month average, so it says that.
        when(summary.projectionMeta(any())).thenReturn(new ProjectionMeta(true, 15, 31));
        when(summary.budgetVsActual(any())).thenReturn(List.of(new BudgetVsActualItem("Eat Out/Order",
                bd(20_000), bd(10_000), bd(10_000), BigDecimal.ZERO, GoalType.CAP,
                BudgetStatus.UNDER, bd(18_000), BigDecimal.ZERO, BudgetStatus.UNDER)));
        when(summary.categoryAverages()).thenReturn(new CategoryAverages(null, null, null, List.of(
                new CategoryAverages.Item("Eat Out/Order", new BigDecimal("7650.40"), null, null, null,
                        bd(20_000), null, 12)), null));

        Insight drift = advisor.monthlyInsights(null).stream()
                .filter(i -> i.type().equals("DRIFT")).findFirst().orElseThrow();

        assertThat(drift.title()).isEqualTo("Eat Out/Order is running 31% above your 12-month average ₹7,650");
    }

    @Test
    void insights_alertsComeFirst_andEachLevelKeepsItsOrder() {
        // Budget order: two drifts (warn) before a breach (alert); the savings gap (warn) is
        // added last. Home shows the first three, so the alert must lead.
        when(summary.projectionMeta(any())).thenReturn(new ProjectionMeta(true, 15, 31));
        when(summary.budgetVsActual(any())).thenReturn(List.of(
                new BudgetVsActualItem("Shopping & Salon", bd(20_000), bd(10_000), bd(10_000), BigDecimal.ZERO,
                        GoalType.CAP, BudgetStatus.UNDER, bd(18_000), BigDecimal.ZERO, BudgetStatus.UNDER),
                new BudgetVsActualItem("Groceries", bd(20_000), bd(10_000), bd(10_000), BigDecimal.ZERO,
                        GoalType.CAP, BudgetStatus.UNDER, bd(18_000), BigDecimal.ZERO, BudgetStatus.UNDER),
                new BudgetVsActualItem("Eat Out/Order", bd(8_500), bd(6_000), bd(2_500), BigDecimal.ZERO,
                        GoalType.CAP, BudgetStatus.UNDER, bd(9_500), BigDecimal.ZERO, BudgetStatus.OVER)));
        when(summary.categoryAverages()).thenReturn(new CategoryAverages(null, null, null, List.of(
                new CategoryAverages.Item("Shopping & Salon", new BigDecimal("7650.40"), null, null, null,
                        bd(20_000), null, 12),
                new CategoryAverages.Item("Groceries", new BigDecimal("7650.40"), null, null, null,
                        bd(20_000), null, 12)), null));
        for (int m = 1; m <= 6; m++) {
            lenient().when(salary.salaryFor(YearMonth.of(2026, m))).thenReturn(bd(100_000));
        }
        when(txns.categoryMonthTotals("expense", "2026-01", "2026-06")).thenReturn(List.of(
                cmt("2026-01", 95_000), cmt("2026-02", 95_000), cmt("2026-03", 95_000),
                cmt("2026-04", 95_000), cmt("2026-05", 95_000), cmt("2026-06", 95_000)));

        List<Insight> insights = advisor.monthlyInsights(null);

        assertThat(insights).extracting(Insight::type, i -> i.figures().get("category"))
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("BUDGET_BREACH", "Eat Out/Order"),
                        org.assertj.core.groups.Tuple.tuple("DRIFT", "Shopping & Salon"),
                        org.assertj.core.groups.Tuple.tuple("DRIFT", "Groceries"),
                        org.assertj.core.groups.Tuple.tuple("SAVINGS_GAP", null));
    }

    @Test
    void savingsHealth_incompleteWithoutIncome() {
        when(salary.salaryFor(YearMonth.of(2026, 7))).thenReturn(null);
        when(txns.incomeByMonth(any(), any())).thenReturn(List.of());
        SavingsHealth h = advisor.savingsHealth();
        assertThat(h.profileComplete()).isFalse();
        assertThat(h.actualSavingsRatePct()).isNull();
    }

    // --- helpers ---------------------------------------------------------------

    private void assertThatThrownByAffordability(String badCategory) {
        try {
            advisor.affordability(bd(1_000), badCategory);
            throw new AssertionError("expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
            assertThat(expected.getMessage()).containsIgnoringCase("unknown category");
        }
    }

    private static BigDecimal bd(long v) {
        return BigDecimal.valueOf(v);
    }

    /** July's flexible money; without commitments or a salary the flexible figures are null. */
    private static FlexibleMoneyService.FlexibleMonth flexMonth(boolean commitmentsSet, BigDecimal salary) {
        boolean ready = commitmentsSet && salary != null;
        return new FlexibleMoneyService.FlexibleMonth(YearMonth.of(2026, 7), salary, commitmentsSet,
                new BigDecimal("52000.00"), List.of(), new BigDecimal("7000.00"), List.of(), BigDecimal.ZERO.setScale(2), List.of(),
                ready ? new BigDecimal("41000.00") : null, new BigDecimal("11800.00"),
                List.of(new FlexibleMoneyService.Over("Utilities", new BigDecimal("600.00"))), ready ? new BigDecimal("28600.00") : null,
                17, 31, ready ? new BigDecimal("1682.35") : null, null, null,
                com.xpsb.eip.service.model.Freshness.of(java.time.LocalDate.of(2026, 7, 15), java.time.LocalDate.of(2026, 7, 14)));
    }

    private static SetAsideService.Item setAside(long id, String name, long balance) {
        return new SetAsideService.Item(id, name, bd(1_000), null, YearMonth.of(2026, 1), null, bd(balance), bd(0), bd(balance));
    }

    private static BudgetVsActualItem capItem(String category, long budget, long actual) {
        return new BudgetVsActualItem(category, bd(budget), bd(actual), bd(budget - actual),
                BigDecimal.ZERO, GoalType.CAP, BudgetStatus.UNDER, bd(actual), BigDecimal.ZERO, BudgetStatus.UNDER);
    }

    private static CategorySubMonthTotal csm(String ym, String cat, String sub, long total) {
        return new CategorySubMonthTotal() {
            public String getYm() { return ym; }
            public String getCategory() { return cat; }
            public String getSubcategory() { return sub; }
            public BigDecimal getTotal() { return bd(total); }
        };
    }

    /** Plain data, not a mock (built inside other stubbings). One expense category per month. */
    private record Cmt(String getYm, String getCategory, BigDecimal getTotal) implements CategoryMonthTotal {}

    private static CategoryMonthTotal cmt(String ym, long total) {
        return new Cmt(ym, "Groceries", bd(total));
    }

    private static MonthTotal month(String ym, long total) {
        return new MonthTotal() {
            public String getYm() { return ym; }
            public BigDecimal getTotal() { return bd(total); }
        };
    }
}
