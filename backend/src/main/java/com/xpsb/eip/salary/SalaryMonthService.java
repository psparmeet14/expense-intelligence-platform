package com.xpsb.eip.salary;

import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.setaside.SetAsideService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/**
 * The salary card (Phase 12) and Home's safe-to-spend (13.2): how much of a month's salary is
 * left, and — for the current month — what can still be spent. All arithmetic is here and in
 * {@link FlexibleMoneyService}; the client only formats.
 *
 * <ul>
 *   <li>{@code left = salary − spent − invested}. Spent is the expense flow (rent and home
 *       support included; card-bill transfers excluded — their purchases are already counted).
 *       Investment is money out of the account too, reported separately.</li>
 *   <li>{@code kept = salary − spent} (invested + left) and {@code keptPct} — the one savings
 *       measure (Phase 13.1); the Advisor's rate is the same thing over several months.</li>
 *   <li>The current month's spending figures are flexible money (Phase 13.3): commitments,
 *       set-asides, {@code flexibleLeft}, {@code perDay} and {@code projectedLeft} — see
 *       {@link FlexibleMoneyService}. {@code typicalMonth} is the typical everyday month.</li>
 *   <li>{@code paidFromSetAsides}: what this month's purchases drew from set-asides, any month.</li>
 * </ul>
 */
@Service
@Transactional(readOnly = true)
public class SalaryMonthService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private final SalaryService salary;
    private final TransactionRepository transactions;
    private final UserProfileRepository profiles;
    private final FlexibleMoneyService flexibleMoney;
    private final SetAsideService setAsides;
    private final Clock clock;

    @Autowired
    public SalaryMonthService(SalaryService salary, TransactionRepository transactions, UserProfileRepository profiles,
                              FlexibleMoneyService flexibleMoney, SetAsideService setAsides) {
        this(salary, transactions, profiles, flexibleMoney, setAsides, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public SalaryMonthService(SalaryService salary, TransactionRepository transactions, UserProfileRepository profiles,
                              FlexibleMoneyService flexibleMoney, SetAsideService setAsides, Clock clock) {
        this.salary = salary;
        this.transactions = transactions;
        this.profiles = profiles;
        this.flexibleMoney = flexibleMoney;
        this.setAsides = setAsides;
        this.clock = clock;
    }

    /**
     * {@code salary}, {@code left}, {@code kept} and {@code keptPct} are null when no salary is
     * set. The current-month fields ({@code daysLeft} to {@code projectedLeft}) are null for any
     * other month and without a salary; the flexible ones also until the commitments are set
     * ({@code commitmentsSet} false), and {@code typicalMonth}/{@code projectedLeft} without
     * history. {@code lastEntry}/{@code behindDays}/{@code behind} (Phase 13.1 freshness) are set
     * for the current month only; when behind, the days left and everything from them are
     * counted from the last entry.
     */
    public record MonthView(YearMonth month, boolean current, BigDecimal salary, BigDecimal spent,
                            BigDecimal invested, BigDecimal left,
                            BigDecimal kept, BigDecimal keptPct, BigDecimal savingsTargetPct,
                            Integer daysLeft, Integer daysInMonth, Boolean commitmentsSet,
                            BigDecimal commitments, List<FlexibleMoneyService.Commitment> commitmentItems,
                            BigDecimal setAsides, List<SetAsideService.Line> setAsideItems,
                            BigDecimal paidFromSetAsides, List<SetAsideService.Line> paidFromItems,
                            BigDecimal flexible, BigDecimal everydaySpent,
                            List<FlexibleMoneyService.Over> overCommitments, BigDecimal flexibleLeft,
                            BigDecimal perDay, BigDecimal typicalMonth, BigDecimal projectedLeft,
                            LocalDate lastEntry, Integer behindDays, boolean behind) {}

    /** The current month by the server's clock. */
    public YearMonth currentMonth() {
        return YearMonth.now(clock);
    }

    public MonthView month(YearMonth month) {
        boolean current = month.equals(YearMonth.now(clock));
        BigDecimal spent = total("expense", month);
        BigDecimal invested = total("investment", month);
        BigDecimal target = profiles.findById(UserProfileRepository.SINGLETON_ID)
                .map(p -> p.getSavingsTargetPct()).orElse(null);
        SetAsideService.MonthView drawn = setAsides.month(month);

        BigDecimal pay = salary.salaryFor(month);
        BigDecimal left = null, kept = null, keptPct = null;
        if (pay != null) {
            left = pay.subtract(spent).subtract(invested).setScale(2, RoundingMode.HALF_UP);
            // Kept (Phase 13.1): what didn't go on spending — invested + left. The one savings measure.
            kept = pay.subtract(spent).setScale(2, RoundingMode.HALF_UP);
            keptPct = kept.multiply(HUNDRED).divide(pay, 1, RoundingMode.HALF_UP);
        }
        if (!current || pay == null) {
            return new MonthView(month, current, pay, spent, invested, left, kept, keptPct, target,
                    null, null, null, null, null, null, null, drawn.drawTotal(), drawn.draws(),
                    null, null, null, null, null, null, null, null, null, false);
        }

        FlexibleMoneyService.FlexibleMonth f = flexibleMoney.current();
        return new MonthView(month, true, pay, spent, invested, left, kept, keptPct, target,
                f.daysLeft(), f.daysInMonth(), f.commitmentsSet(), f.commitments(), f.commitmentItems(),
                f.setAsides(), f.setAsideItems(), f.paidFromSetAsides(), f.paidFromItems(),
                f.flexible(), f.everydaySpent(), f.overCommitments(), f.flexibleLeft(), f.perDay(),
                f.typicalEveryday(), f.projectedLeft(),
                f.freshness().lastEntry(), f.freshness().behindDays(), f.freshness().behind());
    }

    private BigDecimal total(String txnType, YearMonth month) {
        BigDecimal sum = ZERO;
        for (CategoryMonthTotal row : transactions.categoryMonthTotals(txnType, month.toString(), month.toString())) {
            sum = sum.add(row.getTotal());
        }
        return sum.setScale(2, RoundingMode.HALF_UP);
    }
}
