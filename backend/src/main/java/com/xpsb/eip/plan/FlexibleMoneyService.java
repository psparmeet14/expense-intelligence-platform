package com.xpsb.eip.plan;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.salary.SalaryService;
import com.xpsb.eip.service.TypicalSpend;
import com.xpsb.eip.service.model.Freshness;
import com.xpsb.eip.setaside.SetAsideService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Flexible money (Phase 13.3): the one "what can I still spend" figure. Home, the salary card,
 * Plan and "Can I afford it?" all read it from here; the client only formats.
 *
 * <ul>
 *   <li>{@code commitments}: this month's budgets of the five fixed categories
 *       ({@link Categories#FIXED}), each counted in full for the whole month, paid or not.</li>
 *   <li>{@code flexible = salary − commitments − set-aside amounts}.</li>
 *   <li>{@code everydaySpent}, per category, after taking out what set-asides covered: all of it
 *       outside the fixed categories and in a fixed category without a commitment; only what's
 *       above the commitment in a fixed category with one (Investment from the investment
 *       flow).</li>
 *   <li>{@code flexibleLeft = flexible − everydaySpent}; {@code perDay = flexibleLeft ÷ daysLeft}
 *       (today included; counted from the last entry when the data is behind, Phase 13.1).</li>
 *   <li>{@code projectedLeft = flexibleLeft − typicalEveryday × daysLeft ÷ daysInMonth}, where
 *       the typical everyday month is the sum of the per-category medians ({@link TypicalSpend})
 *       outside the fixed categories.</li>
 * </ul>
 * Until the owner has saved the commitments once ({@code commitmentsSet}), the flexible figures
 * are null: the seeded Bills and Investment budgets alone would leave rent out.
 */
@Service
@Transactional(readOnly = true)
public class FlexibleMoneyService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final SalaryService salary;
    private final TransactionRepository transactions;
    private final CategoryBudgetRepository budgets;
    private final UserProfileRepository profiles;
    private final SetAsideService setAsides;
    private final Clock clock;

    @Autowired
    public FlexibleMoneyService(SalaryService salary, TransactionRepository transactions, CategoryBudgetRepository budgets,
                                UserProfileRepository profiles, SetAsideService setAsides) {
        this(salary, transactions, budgets, profiles, setAsides, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public FlexibleMoneyService(SalaryService salary, TransactionRepository transactions, CategoryBudgetRepository budgets,
                                UserProfileRepository profiles, SetAsideService setAsides, Clock clock) {
        this.salary = salary;
        this.transactions = transactions;
        this.budgets = budgets;
        this.profiles = profiles;
        this.setAsides = setAsides;
        this.clock = clock;
    }

    /** A fixed category's commitment this month and what's been paid towards it so far. */
    public record Commitment(String category, BigDecimal amount, BigDecimal paid) {}

    /**
     * This month's flexible money. {@code salary} is null when none is set; {@code flexible} and
     * everything worked out from it are null then, and also until the commitments are set.
     * {@code typicalEveryday}/{@code projectedLeft} are null without history.
     */
    public record FlexibleMonth(YearMonth month, BigDecimal salary, boolean commitmentsSet,
                                BigDecimal commitments, List<Commitment> commitmentItems,
                                BigDecimal setAsides, List<SetAsideService.Line> setAsideItems,
                                BigDecimal paidFromSetAsides, List<SetAsideService.Line> paidFromItems,
                                BigDecimal flexible, BigDecimal everydaySpent, BigDecimal flexibleLeft,
                                int daysLeft, int daysInMonth, BigDecimal perDay,
                                BigDecimal typicalEveryday, BigDecimal projectedLeft, Freshness freshness) {

        /** Salary and commitments are both in: the flexible figures can be shown. */
        public boolean ready() {
            return flexible != null;
        }
    }

    /**
     * Plan's summary line. {@code keeps} is what the plan keeps for sure (the Investment
     * commitment plus the set-asides) and {@code keepsPct} its share of the salary;
     * {@code everydayOver} is how far the everyday budgets add up past the flexible money (null
     * when they fit). Salary-derived figures are null without a salary.
     */
    public record PlanSummary(YearMonth month, BigDecimal salary, boolean commitmentsSet, BigDecimal commitments,
                              BigDecimal setAsides, BigDecimal flexible, BigDecimal flexiblePerDay,
                              BigDecimal keeps, BigDecimal keepsPct, BigDecimal savingsTargetPct,
                              BigDecimal everydayBudgets, BigDecimal everydayOver) {}

    public FlexibleMonth current() {
        YearMonth month = YearMonth.now(clock);
        LocalDate today = LocalDate.now(clock);
        Freshness fresh = Freshness.of(today, transactions.lastEntryOnOrBefore(today));
        int daysInMonth = month.lengthOfMonth();
        int daysLeft = daysLeft(month, today, fresh);

        BigDecimal pay = salary.salaryFor(month);
        boolean commitmentsSet = profile().map(UserProfile::isCommitmentsSet).orElse(false);
        Map<String, BigDecimal> commitmentBy = commitmentsIn(month);
        Map<String, BigDecimal> spentBy = totals("expense", month);
        BigDecimal invested = sum(totals("investment", month).values());

        List<Commitment> items = new ArrayList<>();
        for (String category : Categories.ALL) {
            BigDecimal amount = commitmentBy.get(category);
            if (amount != null) {
                BigDecimal paid = GoalType.forCategory(category) == GoalType.TARGET
                        ? invested : spentBy.getOrDefault(category, ZERO);
                items.add(new Commitment(category, amount, paid));
            }
        }
        BigDecimal commitments = sum(commitmentBy.values());

        SetAsideService.MonthView sa = setAsides.month(month);
        BigDecimal setAsideTotal = sa.amountTotal();
        BigDecimal paidFrom = sa.drawTotal();

        BigDecimal everyday = ZERO;
        Map<String, BigDecimal> netBy = new HashMap<>();
        spentBy.forEach((c, v) -> netBy.put(c, v.subtract(sa.drawsByCategory().getOrDefault(c, ZERO))));
        netBy.put(Categories.INVESTMENT, invested);
        for (Map.Entry<String, BigDecimal> e : netBy.entrySet()) {
            BigDecimal net = e.getValue();
            BigDecimal commitment = Categories.FIXED.contains(e.getKey()) ? commitmentBy.get(e.getKey()) : null;
            everyday = everyday.add(commitment == null ? net : net.subtract(commitment).max(ZERO));
        }
        everyday = everyday.setScale(2, RoundingMode.HALF_UP);

        BigDecimal typical = typicalEveryday(month);
        BigDecimal flexible = null, left = null, perDay = null, projected = null;
        if (pay != null && commitmentsSet) {
            flexible = pay.subtract(commitments).subtract(setAsideTotal).setScale(2, RoundingMode.HALF_UP);
            left = flexible.subtract(everyday);
            perDay = left.divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.HALF_UP);
            projected = typical == null ? null : left.subtract(typical.multiply(BigDecimal.valueOf(daysLeft))
                    .divide(BigDecimal.valueOf(daysInMonth), 2, RoundingMode.HALF_UP));
        }
        return new FlexibleMonth(month, pay, commitmentsSet, commitments, items, setAsideTotal, sa.amounts(),
                paidFrom, sa.draws(), flexible, everyday, left, daysLeft, daysInMonth, perDay, typical, projected, fresh);
    }

    public PlanSummary plan() {
        YearMonth month = YearMonth.now(clock);
        BigDecimal pay = salary.salaryFor(month);
        boolean commitmentsSet = profile().map(UserProfile::isCommitmentsSet).orElse(false);
        BigDecimal target = profile().map(UserProfile::getSavingsTargetPct).orElse(null);
        Map<String, BigDecimal> commitmentBy = commitmentsIn(month);
        BigDecimal commitments = sum(commitmentBy.values());
        BigDecimal setAsideTotal = setAsides.month(month).amountTotal();

        BigDecimal everydayBudgets = ZERO;
        for (CategoryBudget b : budgets.activeOn(month.atDay(1))) {
            if (!Categories.FIXED.contains(b.getCategory())) {
                everydayBudgets = everydayBudgets.add(b.getMonthlyBudget());
            }
        }
        everydayBudgets = everydayBudgets.setScale(2, RoundingMode.HALF_UP);
        BigDecimal keeps = commitmentBy.getOrDefault(Categories.INVESTMENT, ZERO).add(setAsideTotal)
                .setScale(2, RoundingMode.HALF_UP);

        if (pay == null) {
            return new PlanSummary(month, null, commitmentsSet, commitments, setAsideTotal, null, null,
                    keeps, null, target, everydayBudgets, null);
        }
        if (!commitmentsSet) {
            // As in current(): until the commitments are saved once, there's no flexible figure and
            // nothing kept to judge — the fixed budgets on file may leave out the rent.
            return new PlanSummary(month, pay, false, commitments, setAsideTotal, null, null,
                    null, null, target, everydayBudgets, null);
        }
        BigDecimal flexible = pay.subtract(commitments).subtract(setAsideTotal).setScale(2, RoundingMode.HALF_UP);
        BigDecimal perDay = flexible.divide(BigDecimal.valueOf(month.lengthOfMonth()), 2, RoundingMode.HALF_UP);
        BigDecimal keepsPct = keeps.multiply(HUNDRED).divide(pay, 1, RoundingMode.HALF_UP);
        BigDecimal over = everydayBudgets.subtract(flexible);
        return new PlanSummary(month, pay, commitmentsSet, commitments, setAsideTotal, flexible, perDay,
                keeps, keepsPct, target, everydayBudgets, over.signum() > 0 ? over : null);
    }

    // ----------------------------------------------------------------- helpers

    /** The fixed categories' budgets in effect in {@code month}. */
    private Map<String, BigDecimal> commitmentsIn(YearMonth month) {
        Map<String, BigDecimal> out = new HashMap<>();
        for (CategoryBudget b : budgets.activeOn(month.atDay(1))) {
            if (Categories.FIXED.contains(b.getCategory())) {
                out.put(b.getCategory(), b.getMonthlyBudget().setScale(2, RoundingMode.HALF_UP));
            }
        }
        return out;
    }

    /** Sum of the per-category typical months outside the fixed categories; null without history. */
    private BigDecimal typicalEveryday(YearMonth month) {
        Map<String, BigDecimal> medians = TypicalSpend.medians(transactions, "expense", month);
        if (medians == null) {
            return null;
        }
        BigDecimal typical = ZERO;
        for (Map.Entry<String, BigDecimal> e : medians.entrySet()) {
            if (!Categories.FIXED.contains(e.getKey())) {
                typical = typical.add(e.getValue());
            }
        }
        return typical.setScale(2, RoundingMode.HALF_UP);
    }

    /**
     * Days still to spend, today included. When the data is behind (Phase 13.1) the days after
     * the last entry are still unaccounted for, so they count as left; a last entry before this
     * month leaves the whole month.
     */
    public static int daysLeft(YearMonth month, LocalDate today, Freshness fresh) {
        int daysInMonth = month.lengthOfMonth();
        if (!fresh.behind()) {
            return daysInMonth - today.getDayOfMonth() + 1;
        }
        return YearMonth.from(fresh.lastEntry()).equals(month)
                ? daysInMonth - fresh.lastEntry().getDayOfMonth()
                : daysInMonth;
    }

    private java.util.Optional<UserProfile> profile() {
        return profiles.findById(UserProfileRepository.SINGLETON_ID);
    }

    private Map<String, BigDecimal> totals(String txnType, YearMonth month) {
        Map<String, BigDecimal> out = new HashMap<>();
        for (CategoryMonthTotal row : transactions.categoryMonthTotals(txnType, month.toString(), month.toString())) {
            out.merge(row.getCategory(), row.getTotal(), BigDecimal::add);
        }
        return out;
    }

    private static BigDecimal sum(Iterable<BigDecimal> values) {
        BigDecimal total = ZERO;
        for (BigDecimal v : values) {
            total = total.add(v);
        }
        return total.setScale(2, RoundingMode.HALF_UP);
    }
}
