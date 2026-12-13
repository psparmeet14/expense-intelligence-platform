package com.xpsb.eip.salary;

import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.service.model.Freshness;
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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The Overview's salary card (Phase 12): how much of a month's salary is left, and — for the
 * current month — what can still be spent. All arithmetic is here; the client only formats.
 *
 * <ul>
 *   <li>{@code left = salary − spent − invested}. Spent is the expense flow (rent and home
 *       support included; card-bill transfers excluded — their purchases are already counted).
 *       Investment is money out of the account too, reported separately.</li>
 *   <li>{@code committed}: Rent, Home and Investment land as one payment a month. Whatever of
 *       last month's amount isn't recorded yet this month is held back, so "left" isn't
 *       inflated before rent is paid.</li>
 *   <li>{@code typicalMonth}: a usual month outside those lumps — the SUM OF PER-CATEGORY
 *       MEDIANS over the last {@value #TYPICAL_WINDOW} complete months with data (a month
 *       without spend in a category counts 0). Medians shrug off one-offs: one big purchase
 *       doesn't make every month look expensive.</li>
 *   <li>{@code projectedLeft = left − committed − typicalMonth × daysLeft / daysInMonth}.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class SalaryMonthService {

    /** Expense categories paid as one monthly lump (Investment is the investment-flow lump). */
    static final List<String> MONTHLY_LUMPS = List.of("Home", "Rent");
    static final String INVESTMENT = "Investment";
    static final int TYPICAL_WINDOW = 6;

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private final SalaryService salary;
    private final TransactionRepository transactions;
    private final UserProfileRepository profiles;
    private final Clock clock;

    @Autowired
    public SalaryMonthService(SalaryService salary, TransactionRepository transactions, UserProfileRepository profiles) {
        this(salary, transactions, profiles, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public SalaryMonthService(SalaryService salary, TransactionRepository transactions,
                              UserProfileRepository profiles, Clock clock) {
        this.salary = salary;
        this.transactions = transactions;
        this.profiles = profiles;
        this.clock = clock;
    }

    public record Committed(String category, BigDecimal amount) {}

    /**
     * {@code salary}, {@code left} and {@code leftPct} are null when no salary is set; the
     * current-month fields ({@code daysLeft} onward) are null for any other month, and
     * {@code typicalMonth}/{@code projectedLeft} also when there is no history to go on.
     * {@code lastEntry}/{@code behindDays}/{@code behind} (Phase 13.1 freshness) are set for
     * the current month only; when behind, the days left and everything from them are
     * counted from the last entry.
     */
    public record MonthView(YearMonth month, boolean current, BigDecimal salary, BigDecimal spent,
                            BigDecimal invested, BigDecimal left, BigDecimal leftPct,
                            BigDecimal kept, BigDecimal keptPct, BigDecimal savingsTargetPct, Integer daysLeft, Integer daysInMonth,
                            BigDecimal committed, List<Committed> committedItems, BigDecimal perDay,
                            BigDecimal typicalMonth, BigDecimal projectedLeft,
                            LocalDate lastEntry, Integer behindDays, boolean behind) {}

    public MonthView month(YearMonth month) {
        boolean current = month.equals(YearMonth.now(clock));
        Map<String, BigDecimal> spentBy = totals("expense", month, month);
        BigDecimal spent = sum(spentBy.values());
        BigDecimal invested = sum(totals("investment", month, month).values());
        BigDecimal target = profiles.findById(UserProfileRepository.SINGLETON_ID)
                .map(p -> p.getSavingsTargetPct()).orElse(null);

        BigDecimal pay = salary.salaryFor(month);
        if (pay == null) {
            return new MonthView(month, current, null, spent, invested, null, null, null, null, target,
                    null, null, null, null, null, null, null, null, null, false);
        }
        BigDecimal left = pay.subtract(spent).subtract(invested).setScale(2, RoundingMode.HALF_UP);
        BigDecimal leftPct = left.multiply(HUNDRED).divide(pay, 1, RoundingMode.HALF_UP);
        // Kept (Phase 13.1): what didn't go on spending — invested + left. The one savings measure.
        BigDecimal kept = pay.subtract(spent).setScale(2, RoundingMode.HALF_UP);
        BigDecimal keptPct = kept.multiply(HUNDRED).divide(pay, 1, RoundingMode.HALF_UP);
        if (!current) {
            return new MonthView(month, false, pay, spent, invested, left, leftPct, kept, keptPct, target,
                    null, null, null, null, null, null, null, null, null, false);
        }

        int daysInMonth = month.lengthOfMonth();
        LocalDate today = LocalDate.now(clock);
        Freshness fresh = Freshness.of(today, transactions.lastEntryOnOrBefore(today));
        int daysLeft = daysLeft(month, today, fresh);

        List<Committed> committedItems = committed(month, spentBy, invested);
        BigDecimal committed = sum(committedItems.stream().map(Committed::amount).toList());
        BigDecimal perDay = left.subtract(committed).divide(BigDecimal.valueOf(daysLeft), 2, RoundingMode.HALF_UP);

        BigDecimal typical = typicalMonth(month);
        BigDecimal projected = typical == null ? null : left.subtract(committed)
                .subtract(typical.multiply(BigDecimal.valueOf(daysLeft))
                        .divide(BigDecimal.valueOf(daysInMonth), 2, RoundingMode.HALF_UP));

        return new MonthView(month, true, pay, spent, invested, left, leftPct, kept, keptPct, target, daysLeft, daysInMonth,
                committed, committedItems, perDay, typical, projected,
                fresh.lastEntry(), fresh.behindDays(), fresh.behind());
    }

    /**
     * Days still to spend, today included. When the data is behind (Phase 13.1) the days after
     * the last entry are still unaccounted for, so they count as left — the card labels the
     * figures "as of" that entry; a last entry before this month leaves the whole month.
     */
    private static int daysLeft(YearMonth month, LocalDate today, Freshness fresh) {
        int daysInMonth = month.lengthOfMonth();
        if (!fresh.behind()) {
            return daysInMonth - today.getDayOfMonth() + 1;
        }
        return YearMonth.from(fresh.lastEntry()).equals(month)
                ? daysInMonth - fresh.lastEntry().getDayOfMonth()
                : daysInMonth;
    }

    /** Last month's lumps not yet recorded this month (a partly-paid lump holds back the rest). */
    private List<Committed> committed(YearMonth month, Map<String, BigDecimal> spentBy, BigDecimal investedSoFar) {
        YearMonth prev = month.minusMonths(1);
        Map<String, BigDecimal> prevSpent = totals("expense", prev, prev);
        List<Committed> out = new ArrayList<>();
        for (String category : MONTHLY_LUMPS) {
            BigDecimal pending = prevSpent.getOrDefault(category, ZERO)
                    .subtract(spentBy.getOrDefault(category, ZERO));
            if (pending.signum() > 0) {
                out.add(new Committed(category, pending.setScale(2, RoundingMode.HALF_UP)));
            }
        }
        BigDecimal investPending = sum(totals("investment", prev, prev).values()).subtract(investedSoFar);
        if (investPending.signum() > 0) {
            out.add(new Committed(INVESTMENT, investPending.setScale(2, RoundingMode.HALF_UP)));
        }
        return out;
    }

    /** Sum of per-category medians over the last complete months that have data; null if none. */
    private BigDecimal typicalMonth(YearMonth month) {
        YearMonth from = month.minusMonths(TYPICAL_WINDOW);
        YearMonth to = month.minusMonths(1);
        Set<String> dataMonths = new HashSet<>();
        for (String m : transactions.months()) {
            YearMonth ym = YearMonth.parse(m);
            if (!ym.isBefore(from) && !ym.isAfter(to)) {
                dataMonths.add(m);
            }
        }
        if (dataMonths.isEmpty()) {
            return null;
        }
        Map<String, Map<String, BigDecimal>> byCategory = new HashMap<>();
        for (CategoryMonthTotal row : transactions.categoryMonthTotals("expense", from.toString(), to.toString())) {
            if (!MONTHLY_LUMPS.contains(row.getCategory())) {
                byCategory.computeIfAbsent(row.getCategory(), c -> new HashMap<>()).put(row.getYm(), row.getTotal());
            }
        }
        BigDecimal typical = ZERO;
        for (Map<String, BigDecimal> perMonth : byCategory.values()) {
            List<BigDecimal> values = dataMonths.stream().map(m -> perMonth.getOrDefault(m, BigDecimal.ZERO)).sorted().toList();
            typical = typical.add(median(values));
        }
        return typical.setScale(2, RoundingMode.HALF_UP);
    }

    static BigDecimal median(List<BigDecimal> sorted) {
        int n = sorted.size();
        return n % 2 == 1 ? sorted.get(n / 2)
                : sorted.get(n / 2 - 1).add(sorted.get(n / 2)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
    }

    private Map<String, BigDecimal> totals(String txnType, YearMonth from, YearMonth to) {
        Map<String, BigDecimal> out = new HashMap<>();
        for (CategoryMonthTotal row : transactions.categoryMonthTotals(txnType, from.toString(), to.toString())) {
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
