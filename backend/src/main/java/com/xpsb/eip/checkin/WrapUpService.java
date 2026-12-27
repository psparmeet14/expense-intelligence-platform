package com.xpsb.eip.checkin;

import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.salary.SalaryMonthService;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TypicalSpend;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.setaside.SetAsideService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * A finished month, wrapped up (Phase 13.4 part D): on Home for last month, and in Insights for any.
 * Worked out live, so an entry added late changes it. Every figure keeps its one definition: kept from
 * {@link SalaryMonthService}, flexible money from {@link FlexibleMoneyService}, a typical month from
 * {@link TypicalSpend}, budgets from {@link SummaryService}. What set-asides paid is left out of the
 * comparisons, and has its own lines.
 */
@Service
@Transactional(readOnly = true)
public class WrapUpService {

    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    static final int MOST_DIFFERENT = 3;
    static final int MONTHS_IN_A_ROW = 3;

    private final TransactionRepository transactions;
    private final SalaryMonthService salaryMonths;
    private final FlexibleMoneyService flexibleMoney;
    private final SetAsideService setAsides;
    private final SummaryService summary;
    private final Clock clock;

    @Autowired
    public WrapUpService(TransactionRepository transactions, SalaryMonthService salaryMonths,
                         FlexibleMoneyService flexibleMoney, SetAsideService setAsides, SummaryService summary) {
        this(transactions, salaryMonths, flexibleMoney, setAsides, summary, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public WrapUpService(TransactionRepository transactions, SalaryMonthService salaryMonths,
                         FlexibleMoneyService flexibleMoney, SetAsideService setAsides, SummaryService summary,
                         Clock clock) {
        this.transactions = transactions;
        this.salaryMonths = salaryMonths;
        this.flexibleMoney = flexibleMoney;
        this.setAsides = setAsides;
        this.summary = summary;
        this.clock = clock;
    }

    /**
     * Shares of the salary, one decimal: {@code pct = investedPct + unspentPct}. {@code unspentPct} is
     * negative when part of what was invested came from earlier savings. {@code overspent} is how much
     * more than the salary was spent; null when it wasn't.
     */
    public record Kept(BigDecimal pct, BigDecimal investedPct, BigDecimal unspentPct, BigDecimal targetPct,
                       BigDecimal overspent) {}

    /**
     * {@code everythingIn}: the entries reach the month's last day. {@code notRecorded}: commitments with
     * nothing recorded that month, which the last entry can't show, because fixed costs don't count
     * towards it. {@code kept} is null without a salary, and {@code flexibleLeft} for a month without a
     * plan. {@code compared} is false without earlier months to compare with. {@code overBudget}: over
     * their budget in this month and the two before it.
     */
    public record WrapUp(YearMonth month, LocalDate lastEntry, boolean everythingIn, List<String> notRecorded,
                         Kept kept, BigDecimal flexibleLeft, boolean compared, List<Difference> different,
                         List<SetAsideService.MonthEnd> setAsides, List<String> overBudget) {}

    public WrapUp of(YearMonth month) {
        if (!month.isBefore(YearMonth.now(clock))) {
            throw new UnprocessableException(month + " isn't over yet, so there's nothing to wrap up");
        }
        LocalDate lastEntry = transactions.lastEntryOnOrBefore(LocalDate.now(clock));
        FlexibleMoneyService.PastMonth plan = flexibleMoney.past(month);
        Map<String, BigDecimal> typical = TypicalSpend.medians(transactions, "expense", month);
        List<String> notRecorded = plan.commitmentItems().stream().filter(c -> c.paid().signum() == 0)
                .map(FlexibleMoneyService.Commitment::category).toList();
        return new WrapUp(month, lastEntry, lastEntry != null && !lastEntry.isBefore(month.atEndOfMonth()), notRecorded,
                kept(salaryMonths.month(month)), plan.flexibleLeft(), typical != null,
                typical == null ? List.of() : different(month, typical, notRecorded), setAsides.monthEnds(month),
                overBudget(month));
    }

    private static Kept kept(SalaryMonthService.MonthView m) {
        if (m.salary() == null) {
            return null;
        }
        BigDecimal investedPct = m.invested().multiply(HUNDRED).divide(m.salary(), 1, RoundingMode.HALF_UP);
        return new Kept(m.keptPct(), investedPct, m.keptPct().subtract(investedPct), m.savingsTargetPct(),
                m.kept().signum() < 0 ? m.kept().negate() : null);
    }

    /**
     * The categories furthest from their typical month, up or down, the furthest first. A commitment with
     * nothing recorded has its own line: "less than usual" would only repeat it.
     */
    private List<Difference> different(YearMonth month, Map<String, BigDecimal> typical, List<String> notRecorded) {
        Map<String, BigDecimal> spent = new HashMap<>();
        for (CategoryMonthTotal row : transactions.categoryMonthTotals("expense", month.toString(), month.toString())) {
            spent.merge(row.getCategory(), row.getTotal(), BigDecimal::add);
        }
        setAsides.month(month).drawsByCategory().forEach((c, v) -> spent.merge(c, v.negate(), BigDecimal::add));
        Set<String> categories = new TreeSet<>(typical.keySet());
        categories.addAll(spent.keySet());
        notRecorded.forEach(categories::remove);
        return categories.stream()
                .map(c -> Difference.of(c, spent.getOrDefault(c, ZERO), typical.getOrDefault(c, ZERO)))
                .filter(Difference::standsOut)
                .sorted(Comparator.comparing((Difference d) -> d.amount().abs()).reversed())
                .limit(MOST_DIFFERENT)
                .toList();
    }

    /** Over their budget in {@code month} and the two before it, each against that month's own budget. */
    private List<String> overBudget(YearMonth month) {
        Set<String> all = null;
        for (int back = 0; back < MONTHS_IN_A_ROW; back++) {
            Set<String> over = summary.budgetVsActual(month.minusMonths(back)).stream()
                    .filter(i -> i.goalType() == GoalType.CAP && i.status() == BudgetStatus.OVER)
                    .map(BudgetVsActualItem::category).collect(Collectors.toCollection(TreeSet::new));
            if (all == null) {
                all = over;
            } else {
                all.retainAll(over);
            }
        }
        return List.copyOf(all);
    }
}
