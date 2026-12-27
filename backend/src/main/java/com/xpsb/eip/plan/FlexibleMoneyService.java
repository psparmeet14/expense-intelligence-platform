package com.xpsb.eip.plan;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.repository.projection.CategoryTotal;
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
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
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
 *   <li>{@code everydaySpent}, after taking out what set-asides covered: spending outside the fixed
 *       categories, and in a fixed category without a commitment.</li>
 *   <li>{@code overCommitments}: what went above a commitment, per category (Investment from the
 *       investment flow). It comes out of flexible money too, but isn't everyday spending.</li>
 *   <li>{@code flexibleLeft = flexible − everydaySpent − overCommitments}; {@code perDay =
 *       flexibleLeft ÷ daysLeft} (today included; counted from the last entry when the data is
 *       behind, Phase 13.1).</li>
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

    /** How far a fixed category went above its commitment. */
    public record Over(String category, BigDecimal amount) {}

    /** What came out of flexible money, per category: everyday spending, and what went above a commitment. */
    public record Outgo(Map<String, BigDecimal> everyday, Map<String, BigDecimal> overCommitments) {

        /** The commitments that were exceeded, the furthest first. */
        public List<Over> overs() {
            return overCommitments.entrySet().stream().filter(e -> e.getValue().signum() > 0)
                    .map(e -> new Over(e.getKey(), e.getValue()))
                    .sorted(Comparator.comparing(Over::amount).reversed().thenComparing(Over::category)).toList();
        }

        private BigDecimal total() {
            return sum(everyday.values()).add(sum(overCommitments.values()));
        }
    }

    /**
     * This month's flexible money. {@code salary} is null when none is set; {@code flexible} and
     * everything worked out from it are null then, and also until the commitments are set.
     * {@code typicalEveryday}/{@code projectedLeft} are null without history.
     */
    public record FlexibleMonth(YearMonth month, BigDecimal salary, boolean commitmentsSet,
                                BigDecimal commitments, List<Commitment> commitmentItems,
                                BigDecimal setAsides, List<SetAsideService.Line> setAsideItems,
                                BigDecimal paidFromSetAsides, List<SetAsideService.Line> paidFromItems,
                                BigDecimal flexible, BigDecimal everydaySpent, List<Over> overCommitments,
                                BigDecimal flexibleLeft, int daysLeft, int daysInMonth, BigDecimal perDay,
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

    /**
     * A finished month against its plan (Phase 13.4 part D); what went above a commitment comes off
     * {@code flexibleLeft} as well. {@code flexible} and {@code flexibleLeft} are null, and {@code commitmentItems} empty, for a month without a plan: before the commitments
     * were first saved, or without a salary.
     */
    public record PastMonth(YearMonth month, BigDecimal flexible, BigDecimal everydaySpent, BigDecimal flexibleLeft,
                            List<Commitment> commitmentItems) {}

    public FlexibleMonth current() {
        YearMonth month = YearMonth.now(clock);
        LocalDate today = LocalDate.now(clock);
        Freshness fresh = Freshness.of(today, transactions.lastEntryOnOrBefore(today));
        int daysInMonth = month.lengthOfMonth();
        int daysLeft = daysLeft(month, today, fresh);

        BigDecimal pay = salary.salaryFor(month);
        boolean commitmentsSet = profile().map(UserProfile::isCommitmentsSet).orElse(false);
        Map<String, BigDecimal> commitmentBy = commitmentsIn(month);
        Spent spent = spentIn(month, month.atEndOfMonth());
        BigDecimal commitments = sum(commitmentBy.values());
        SetAsideService.MonthView sa = spent.setAsides();
        BigDecimal setAsideTotal = sa.amountTotal();
        Outgo out = outgo(commitmentBy, spent);

        BigDecimal typical = typicalEveryday(month);
        BigDecimal flexible = null, left = null, perDay = null, projected = null;
        if (pay != null && commitmentsSet) {
            flexible = flexible(pay, commitments, setAsideTotal);
            left = flexible.subtract(out.total());
            perDay = left.divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.HALF_UP);
            projected = typical == null ? null : left.subtract(typical.multiply(BigDecimal.valueOf(daysLeft))
                    .divide(BigDecimal.valueOf(daysInMonth), 2, RoundingMode.HALF_UP));
        }
        return new FlexibleMonth(month, pay, commitmentsSet, commitments, commitmentItems(commitmentBy, spent),
                setAsideTotal, sa.amounts(), sa.drawTotal(), sa.draws(), flexible, sum(out.everyday().values()),
                out.overs(), left, daysLeft, daysInMonth, perDay, typical, projected, fresh);
    }

    // ------------------------------------------- past days and months (Phase 13.4 part D)

    /** How a finished month went against its plan, by the same sums as {@link #current()}. */
    public PastMonth past(YearMonth month) {
        Map<String, BigDecimal> commitmentBy = commitmentsIn(month);
        Spent spent = spentIn(month, month.atEndOfMonth());
        Outgo out = outgo(commitmentBy, spent);
        BigDecimal flexible = plannedFlexible(month);
        return new PastMonth(month, flexible, sum(out.everyday().values()),
                flexible == null ? null : flexible.subtract(out.total()),
                flexible == null ? List.of() : commitmentItems(commitmentBy, spent));
    }

    /**
     * What came out of flexible money from {@code from} to {@code to}, both included: how much each
     * part of {@link #current()} rose over those days. Days in two months add the two months' parts,
     * because a commitment starts again on the 1st.
     */
    public Outgo between(LocalDate from, LocalDate to) {
        Outgo out = new Outgo(new HashMap<>(), new HashMap<>());
        for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(to)); m = m.plusMonths(1)) {
            Map<String, BigDecimal> commitmentBy = commitmentsIn(m);
            LocalDate last = to.isBefore(m.atEndOfMonth()) ? to : m.atEndOfMonth();
            Outgo upTo = outgo(commitmentBy, spentIn(m, last));
            upTo.everyday().forEach((c, v) -> out.everyday().merge(c, v, BigDecimal::add));
            upTo.overCommitments().forEach((c, v) -> out.overCommitments().merge(c, v, BigDecimal::add));
            if (from.isAfter(m.atDay(1))) {
                Outgo before = outgo(commitmentBy, spentIn(m, from.minusDays(1)));
                before.everyday().forEach((c, v) -> out.everyday().merge(c, v.negate(), BigDecimal::add));
                before.overCommitments().forEach((c, v) -> out.overCommitments().merge(c, v.negate(), BigDecimal::add));
            }
        }
        return out;
    }

    /**
     * What the plan allows from {@code from} to {@code to}, both included: each day's share of its
     * month's flexible money. Null when any of those days is in a month without a plan.
     */
    public BigDecimal allowedBetween(LocalDate from, LocalDate to) {
        BigDecimal allowed = ZERO;
        for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(to)); m = m.plusMonths(1)) {
            BigDecimal flexible = plannedFlexible(m);
            if (flexible == null) {
                return null;
            }
            allowed = allowed.add(flexible.multiply(BigDecimal.valueOf(daysIn(m, from, to)))
                    .divide(BigDecimal.valueOf(m.lengthOfMonth()), 2, RoundingMode.HALF_UP));
        }
        return allowed;
    }

    /** How many of the days from {@code from} to {@code to}, both included, are in {@code month}. */
    public static int daysIn(YearMonth month, LocalDate from, LocalDate to) {
        LocalDate first = from.isAfter(month.atDay(1)) ? from : month.atDay(1);
        LocalDate last = to.isBefore(month.atEndOfMonth()) ? to : month.atEndOfMonth();
        return (int) Math.max(0, ChronoUnit.DAYS.between(first, last) + 1);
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
        BigDecimal flexible = flexible(pay, commitments, setAsideTotal);
        BigDecimal perDay = flexible.divide(BigDecimal.valueOf(month.lengthOfMonth()), 2, RoundingMode.HALF_UP);
        BigDecimal keepsPct = keeps.multiply(HUNDRED).divide(pay, 1, RoundingMode.HALF_UP);
        BigDecimal over = everydayBudgets.subtract(flexible);
        return new PlanSummary(month, pay, commitmentsSet, commitments, setAsideTotal, flexible, perDay,
                keeps, keepsPct, target, everydayBudgets, over.signum() > 0 ? over : null);
    }

    // ----------------------------------------------------------------- helpers

    private static BigDecimal flexible(BigDecimal pay, BigDecimal commitments, BigDecimal setAsides) {
        return pay.subtract(commitments).subtract(setAsides).setScale(2, RoundingMode.HALF_UP);
    }

    /** {@code month}'s flexible money; null before the commitments were first saved, or without a salary. */
    private BigDecimal plannedFlexible(YearMonth month) {
        LocalDate since = profile().filter(UserProfile::isCommitmentsSet).map(UserProfile::getCommitmentsSince).orElse(null);
        BigDecimal pay = salary.salaryFor(month);
        if (since == null || month.isBefore(YearMonth.from(since)) || pay == null) {
            return null;
        }
        return flexible(pay, sum(commitmentsIn(month).values()), setAsides.month(month).amountTotal());
    }

    /** A month's money out up to a day: expenses per category, investments, and the set-asides' part. */
    private record Spent(Map<String, BigDecimal> byCategory, BigDecimal invested, SetAsideService.MonthView setAsides) {}

    /** Up to the month's last day means all of it, entries dated ahead included. */
    private Spent spentIn(YearMonth month, LocalDate upTo) {
        if (!upTo.isBefore(month.atEndOfMonth())) {
            return new Spent(totals("expense", month), sum(totals("investment", month).values()), setAsides.month(month));
        }
        return new Spent(totals("expense", month, upTo), sum(totals("investment", month, upTo).values()),
                setAsides.month(month, upTo));
    }

    /**
     * What came out of flexible money, after what set-asides covered: all of a category's spending, or
     * only the part above its commitment in a fixed category that has one.
     */
    private static Outgo outgo(Map<String, BigDecimal> commitmentBy, Spent spent) {
        Map<String, BigDecimal> net = new HashMap<>();
        spent.byCategory().forEach((c, v) ->
                net.put(c, v.subtract(spent.setAsides().drawsByCategory().getOrDefault(c, ZERO))));
        net.put(Categories.INVESTMENT, spent.invested());
        Outgo out = new Outgo(new HashMap<>(), new HashMap<>());
        net.forEach((c, v) -> {
            BigDecimal commitment = Categories.FIXED.contains(c) ? commitmentBy.get(c) : null;
            if (commitment == null) {
                out.everyday().put(c, v);
            } else {
                out.overCommitments().put(c, v.subtract(commitment).max(ZERO));
            }
        });
        return out;
    }

    private static List<Commitment> commitmentItems(Map<String, BigDecimal> commitmentBy, Spent spent) {
        List<Commitment> items = new ArrayList<>();
        for (String category : Categories.ALL) {
            BigDecimal amount = commitmentBy.get(category);
            if (amount != null) {
                BigDecimal paid = GoalType.forCategory(category) == GoalType.TARGET
                        ? spent.invested() : spent.byCategory().getOrDefault(category, ZERO);
                items.add(new Commitment(category, amount, paid));
            }
        }
        return items;
    }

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

    private Map<String, BigDecimal> totals(String txnType, YearMonth month, LocalDate upTo) {
        Map<String, BigDecimal> out = new HashMap<>();
        for (CategoryTotal row : transactions.categoryTotalsBetween(txnType, month.atDay(1), upTo)) {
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
