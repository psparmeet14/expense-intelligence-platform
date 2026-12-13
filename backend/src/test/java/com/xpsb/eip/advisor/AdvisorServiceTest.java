package com.xpsb.eip.advisor;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.repository.projection.CategorySubMonthTotal;
import com.xpsb.eip.repository.projection.MonthTotal;
import com.xpsb.eip.salary.SalaryService;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.service.model.CategoryAverages;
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
 * "current month" deterministic. Base scenario: income ₹100,000 · savings target 20% (₹20k)
 * · essential avg ₹30k · discretionary spent this month ₹5k → discretionary budget ₹50k,
 * room-before ₹45k. stretchShare default 0.5 → the STRETCH threshold is ₹22,500.
 */
class AdvisorServiceTest {

    private final Clock clock = Clock.fixed(Instant.parse("2026-07-15T00:00:00Z"), ZoneOffset.UTC);
    private SummaryService summary;
    private TransactionRepository txns;
    private UserProfileRepository profiles;
    private SalaryService salary;
    private NatureClassifier nature;
    private UserProfile profile;
    private AdvisorService advisor;

    @BeforeEach
    void setUp() {
        summary = mock(SummaryService.class);
        txns = mock(TransactionRepository.class);
        profiles = mock(UserProfileRepository.class);
        salary = mock(SalaryService.class);
        nature = mock(NatureClassifier.class);
        profile = mock(UserProfile.class);
        advisor = new AdvisorService(summary, txns, profiles, salary, nature, new AdvisorProps(), clock);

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

    // --- affordability bands ---------------------------------------------------

    @Test
    void comfortable_smallDiscretionaryPurchase() {
        AffordabilityVerdict v = advisor.affordability(bd(10_000), null);
        assertThat(v.band()).isEqualTo(Band.COMFORTABLE);
        assertThat(v.incomeUsed()).isEqualByComparingTo(bd(100_000));
        assertThat(v.savingsTargetMonthly()).isEqualByComparingTo(bd(20_000));
        assertThat(v.essentialAvgMonthly()).isEqualByComparingTo(bd(30_000));
        assertThat(v.roomBefore()).isEqualByComparingTo(bd(45_000));
        assertThat(v.roomAfter()).isEqualByComparingTo(bd(35_000));
    }

    @Test
    void stretchThreshold_boundary_isExclusive() {
        // Exactly half the room (₹22,500) is still COMFORTABLE; one rupee more is a STRETCH.
        assertThat(advisor.affordability(bd(22_500), null).band()).isEqualTo(Band.COMFORTABLE);
        assertThat(advisor.affordability(bd(22_501), null).band()).isEqualTo(Band.STRETCH);
    }

    @Test
    void postpone_boundary_atRoom() {
        // Exactly at the room is affordable (STRETCH, since it eats most of it); one over is POSTPONE.
        assertThat(advisor.affordability(bd(45_000), null).band()).isEqualTo(Band.STRETCH);
        assertThat(advisor.affordability(bd(45_001), null).band()).isEqualTo(Band.POSTPONE);
    }

    @Test
    void postpone_reportsAffordableNextMonthWhenFreshRoomCovers() {
        AffordabilityVerdict fits = advisor.affordability(bd(50_000), null);   // == discretionary budget
        assertThat(fits.band()).isEqualTo(Band.POSTPONE);
        assertThat(fits.affordableNextMonth()).isTrue();

        AffordabilityVerdict tooBig = advisor.affordability(bd(60_000), null);  // > a full month's room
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
    }

    @Test
    void comfortable_withinCategoryCapAndRoom() {
        when(summary.budgetVsActual(YearMonth.of(2026, 7))).thenReturn(List.of(
                capItem("Eat Out/Order", 8_000, 5_000)));
        assertThat(advisor.affordability(bd(2_000), "Eat Out/Order").band()).isEqualTo(Band.COMFORTABLE);
    }

    @Test
    void unknownCategory_rejected() {
        assertThatThrownByAffordability("Groggeries");
    }

    // --- profile-incomplete + income fallback ----------------------------------

    @Test
    void profileIncomplete_whenNoIncomeAnywhere() {
        when(salary.salaryFor(YearMonth.of(2026, 7))).thenReturn(null);
        when(txns.incomeByMonth(any(), any())).thenReturn(List.of());
        AffordabilityVerdict v = advisor.affordability(bd(10_000), null);
        assertThat(v.band()).isEqualTo(Band.PROFILE_INCOMPLETE);
        assertThat(v.note()).contains("income");
    }

    @Test
    void incomeFallsBackToTrailingIncomeRowsWhenNoSalarySet() {
        when(salary.salaryFor(YearMonth.of(2026, 7))).thenReturn(null);
        when(txns.incomeByMonth("2026-01", "2026-06")).thenReturn(List.of(
                month("2026-05", 100_000), month("2026-06", 100_000)));   // avg 100k
        AffordabilityVerdict v = advisor.affordability(bd(10_000), null);
        assertThat(v.band()).isEqualTo(Band.COMFORTABLE);
        assertThat(v.incomeUsed()).isEqualByComparingTo(bd(100_000));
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
