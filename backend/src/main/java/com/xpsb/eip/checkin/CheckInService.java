package com.xpsb.eip.checkin;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TypicalSpend;
import com.xpsb.eip.service.UnprocessableException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The card at the top of Home (Phase 13.4 part D), never more than one: last month's wrap-up until it's
 * done, then the check-in for the last full week, Monday to Sunday, until that's done. Only "done" is
 * stored; the figures are worked out each time, by the same definitions as the rest of Home.
 */
@Service
@Transactional(readOnly = true)
public class CheckInService {

    static final String WEEK = "week";
    static final String MONTH = "month";
    /** A backup older than this is worth saying. */
    static final int BACKUP_DAYS = 3;
    private static final BigDecimal ZERO = BigDecimal.ZERO.setScale(2);

    private final TransactionRepository transactions;
    private final UserProfileRepository profiles;
    private final FlexibleMoneyService flexibleMoney;
    private final SummaryService summary;
    private final WrapUpService wrapUps;
    private final Clock clock;

    @Autowired
    public CheckInService(TransactionRepository transactions, UserProfileRepository profiles,
                          FlexibleMoneyService flexibleMoney, SummaryService summary, WrapUpService wrapUps) {
        this(transactions, profiles, flexibleMoney, summary, wrapUps, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public CheckInService(TransactionRepository transactions, UserProfileRepository profiles,
                          FlexibleMoneyService flexibleMoney, SummaryService summary, WrapUpService wrapUps, Clock clock) {
        this.transactions = transactions;
        this.profiles = profiles;
        this.flexibleMoney = flexibleMoney;
        this.summary = summary;
        this.wrapUps = wrapUps;
        this.clock = clock;
    }

    /** What Home shows: one of the two, or neither. {@code backupDaysAgo} is set only when it's too long ago. */
    public record Card(Week week, WrapUpService.WrapUp wrapUp, Integer backupDaysAgo) {}

    /**
     * A budget this month is heading over; {@code commitment} for a fixed category's. {@code over}: by how
     * much, once it's over already, else null.
     */
    public record HeadingOver(String category, BigDecimal budget, boolean commitment, BigDecimal over) {}

    /**
     * The last full week. {@code spent} is how much "everyday spent" rose over its days,
     * {@code overCommitments} what went above a commitment in them, and {@code allowed} their share of
     * the plan: null when any of them is in a month without one.
     * {@code above} is the everyday category furthest above its usual week, if any stands out;
     * {@code compared} is false without earlier months to compare with. {@code perDay} is Home's safe to
     * spend today, or {@code over} how far past it the month is; both null until there's a plan.
     */
    public record Week(LocalDate start, LocalDate end, LocalDate lastEntry, boolean everythingIn,
                       BigDecimal spent, List<FlexibleMoneyService.Over> overCommitments, BigDecimal allowed,
                       boolean compared, Difference above,
                       List<HeadingOver> headingOver, BigDecimal perDay, BigDecimal over) {}

    public Card card() {
        LocalDate today = LocalDate.now(clock);
        YearMonth lastMonth = YearMonth.from(today).minusMonths(1);
        Optional<UserProfile> profile = profiles.findById(UserProfileRepository.SINGLETON_ID);

        // Only months that had a plan: before that, a wrap-up on Home would just hide the check-in.
        LocalDate since = profile.map(UserProfile::getCommitmentsSince).orElse(null);
        if (since != null && !lastMonth.isBefore(YearMonth.from(since))
                && !profiles.checkedIn(MONTH, lastMonth.atDay(1))) {
            return new Card(null, wrapUps.of(lastMonth), backupDaysAgo(profile, today));
        }

        LocalDate start = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).minusWeeks(1);
        boolean started = transactions.lastEntryOnOrBefore(start.plusDays(6)) != null;
        if (started && !profiles.checkedIn(WEEK, start)) {
            return new Card(week(start, today), null, backupDaysAgo(profile, today));
        }
        return new Card(null, null, null);
    }

    /** Marks a period's card done, whichever is on Home by now. Twice is the same as once. */
    @Transactional
    public void done(String kind, LocalDate start) {
        if (start == null || !(WEEK.equals(kind) || MONTH.equals(kind))) {
            throw new BadRequestException("say which: a week or a month, and its first day");
        }
        boolean week = WEEK.equals(kind);
        if (week ? start.getDayOfWeek() != DayOfWeek.MONDAY : start.getDayOfMonth() != 1) {
            throw new BadRequestException(week ? "a week starts on a Monday" : "a month starts on the 1st");
        }
        LocalDate next = week ? start.plusWeeks(1) : start.plusMonths(1);
        if (next.isAfter(LocalDate.now(clock))) {
            throw new UnprocessableException("that " + kind + " isn't over yet");
        }
        profiles.markCheckedIn(kind, start);
    }

    private Week week(LocalDate start, LocalDate today) {
        LocalDate end = start.plusDays(6);
        LocalDate lastEntry = transactions.lastEntryOnOrBefore(today);
        FlexibleMoneyService.Outgo out = flexibleMoney.between(start, end);
        Map<String, BigDecimal> spentBy = out.everyday();
        BigDecimal allowed = flexibleMoney.allowedBetween(start, end);
        // Without a plan nothing says which fixed costs are commitments, so rent would read as
        // everyday spending: the fixed categories are left out then.
        BigDecimal spent = ZERO;
        for (Map.Entry<String, BigDecimal> e : spentBy.entrySet()) {
            if (allowed != null || !Categories.FIXED.contains(e.getKey())) {
                spent = spent.add(e.getValue());
            }
        }
        List<FlexibleMoneyService.Over> overs = allowed == null ? List.of() : out.overs();

        Map<String, BigDecimal> usual = usualBetween(start, end);
        Difference above = usual == null ? null : spentBy.entrySet().stream()
                .filter(e -> !Categories.FIXED.contains(e.getKey()))   // paid on one day, so always "above"
                .map(e -> Difference.of(e.getKey(), e.getValue(), usual.getOrDefault(e.getKey(), ZERO)))
                .filter(d -> d.amount().signum() > 0 && d.standsOut())
                .max(Comparator.comparing(Difference::amount)).orElse(null);

        FlexibleMoneyService.FlexibleMonth now = flexibleMoney.current();
        boolean overspent = now.ready() && now.flexibleLeft().signum() < 0;
        return new Week(start, end, lastEntry, lastEntry != null && !lastEntry.isBefore(end),
                spent.setScale(2, RoundingMode.HALF_UP), overs, allowed, usual != null, above, headingOver(start, overs),
                now.ready() && !overspent ? now.perDay() : null, overspent ? now.flexibleLeft().negate() : null);
    }

    /** Each everyday category's typical month, for these days' share of it; null without history. */
    private Map<String, BigDecimal> usualBetween(LocalDate from, LocalDate to) {
        Map<String, BigDecimal> out = new HashMap<>();
        for (YearMonth m = YearMonth.from(from); !m.isAfter(YearMonth.from(to)); m = m.plusMonths(1)) {
            Map<String, BigDecimal> typical = TypicalSpend.medians(transactions, "expense", m);
            if (typical == null) {
                return null;
            }
            BigDecimal days = BigDecimal.valueOf(FlexibleMoneyService.daysIn(m, from, to));
            BigDecimal length = BigDecimal.valueOf(m.lengthOfMonth());
            typical.forEach((c, v) -> out.merge(c, v.multiply(days).divide(length, 2, RoundingMode.HALF_UP), BigDecimal::add));
        }
        return out;
    }

    /**
     * This month's budgets over or heading over, as in "Needs attention"; the furthest over first. A commitment
     * that went over in the week, this same month, has its own line already.
     */
    private List<HeadingOver> headingOver(LocalDate start, List<FlexibleMoneyService.Over> overs) {
        Set<String> said = YearMonth.from(start).equals(YearMonth.now(clock))
                ? overs.stream().map(FlexibleMoneyService.Over::category).collect(Collectors.toSet()) : Set.of();
        return summary.budgetVsActual(summary.currentMonth()).stream()
                .filter(i -> i.goalType() == GoalType.CAP && i.projectedStatus() == BudgetStatus.OVER)
                .filter(i -> !said.contains(i.category()))
                .sorted(Comparator.comparing(i -> i.budget().subtract(i.projectedActual())))
                .map(i -> new HeadingOver(i.category(), i.budget(), Categories.FIXED.contains(i.category()),
                        i.status() == BudgetStatus.OVER ? i.delta().negate() : null))
                .toList();
    }

    private Integer backupDaysAgo(Optional<UserProfile> profile, LocalDate today) {
        return profile.map(UserProfile::getLastBackupAt)
                .map(at -> (int) ChronoUnit.DAYS.between(at.atZoneSameInstant(clock.getZone()).toLocalDate(), today))
                .filter(days -> days > BACKUP_DAYS).orElse(null);
    }
}
