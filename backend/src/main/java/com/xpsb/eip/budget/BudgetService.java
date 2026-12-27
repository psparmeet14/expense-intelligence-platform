package com.xpsb.eip.budget;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.TypicalSpend;
import com.xpsb.eip.service.UnprocessableException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Phase 10 budget settings: the budgets in effect this month, and changes to them.
 *
 * <p>A change applies from the CURRENT month onward and never touches a past month — budgets
 * are date-versioned rows, so the row active this month is ended the day before the month
 * starts and a new row begins on the 1st. Past budget-vs-actual views keep reading the old
 * row. Re-editing within the same month replaces that month's row in place.
 */
@Service
public class BudgetService {

    /** DECIMAL(12,2): ten integer digits. */
    private static final BigDecimal MAX_BUDGET = new BigDecimal("9999999999.99");
    private static final BigDecimal FILL_STEP = BigDecimal.valueOf(500);

    private final CategoryBudgetRepository budgets;
    private final TransactionRepository transactions;
    private final UserProfileRepository profiles;
    private final Clock clock;

    @Autowired
    public BudgetService(CategoryBudgetRepository budgets, TransactionRepository transactions,
                         UserProfileRepository profiles) {
        this(budgets, transactions, profiles, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public BudgetService(CategoryBudgetRepository budgets, TransactionRepository transactions,
                         UserProfileRepository profiles, Clock clock) {
        this.budgets = budgets;
        this.transactions = transactions;
        this.profiles = profiles;
        this.clock = clock;
    }

    /**
     * One row per category, in taxonomy order; {@code budget}/{@code since} null = no budget.
     * {@code typical} (Phase 13.1) is the category's typical month ({@link TypicalSpend}) —
     * Investment from the investment flow — null without history or spend in the window.
     * {@code suggested} is what "Fill with my typical" puts in a spending budget's box: the
     * typical month rounded up to the next ₹500; null for the Investment target and without one.
     * {@code commitment} (Phase 13.3) marks the five fixed categories, whose budget is a monthly
     * commitment counted in full rather than a limit.
     */
    public record Setting(String category, GoalType goalType, BigDecimal budget, LocalDate since, BigDecimal typical,
                          BigDecimal suggested, boolean commitment) {}

    /** {@code commitmentsSet}: the owner has saved the monthly commitments at least once. */
    public record Settings(YearMonth month, List<Setting> items, boolean commitmentsSet) {}

    /** {@code budget} null removes the category's budget from this month on. */
    public record Change(String category, BigDecimal budget) {}

    @Transactional(readOnly = true)
    public Settings current() {
        YearMonth month = YearMonth.now(clock);
        Map<String, CategoryBudget> active = activeOn(month.atDay(1));
        Map<String, BigDecimal> spendTypical = orEmpty(TypicalSpend.medians(transactions, "expense", month));
        Map<String, BigDecimal> investTypical = orEmpty(TypicalSpend.medians(transactions, "investment", month));
        List<Setting> items = Categories.ALL.stream()
                .map(category -> {
                    CategoryBudget b = active.get(category);
                    GoalType goalType = GoalType.forCategory(category);
                    BigDecimal typical = (goalType == GoalType.TARGET ? investTypical : spendTypical).get(category);
                    BigDecimal suggested = goalType == GoalType.CAP ? roundUpToFill(typical) : null;
                    return new Setting(category, goalType,
                            b == null ? null : b.getMonthlyBudget(), b == null ? null : b.getEffectiveFrom(),
                            typical, suggested, Categories.FIXED.contains(category));
                })
                .toList();
        boolean commitmentsSet = profiles.findById(UserProfileRepository.SINGLETON_ID)
                .map(UserProfile::isCommitmentsSet).orElse(false);
        return new Settings(month, items, commitmentsSet);
    }

    @Transactional
    public Settings update(List<Change> changes) {
        return update(changes, false);
    }

    /**
     * All-or-nothing: every change is validated before the first write. {@code commitments}: the
     * save comes from Plan's monthly commitments, so from now on they count as set (Phase 13.3).
     */
    @Transactional
    public Settings update(List<Change> changes, boolean commitments) {
        validate(changes);
        LocalDate from = YearMonth.now(clock).atDay(1);
        Map<String, CategoryBudget> active = activeOn(from);
        for (Change change : changes) {
            BigDecimal amount = change.budget() == null ? null : change.budget().setScale(2, RoundingMode.UNNECESSARY);
            apply(change.category(), amount, active.get(change.category()), from);
        }
        budgets.flush();
        if (commitments) {
            // A direct update, so the profile's version stays put: Plan's profile form read it when
            // the tab opened, and saving the commitments mustn't turn its next save into a 409.
            profiles.markCommitmentsSet(from);
        }
        return current();
    }

    private void apply(String category, BigDecimal amount, CategoryBudget active, LocalDate from) {
        boolean unchanged = active == null
                ? amount == null
                : amount != null && active.getMonthlyBudget().compareTo(amount) == 0;
        if (unchanged) {
            return;   // keep the row (and its "since") as it is
        }
        // Exactly one row may apply in any month from `from` on: drop anything scheduled later.
        budgets.deleteAll(budgets.startingAfter(category, from));
        if (active != null) {
            if (active.getEffectiveFrom().equals(from)) {
                if (amount == null) {
                    budgets.delete(active);
                } else {
                    active.setMonthlyBudget(amount);
                }
                return;
            }
            active.endOn(from.minusDays(1));
        }
        if (amount != null) {
            budgets.save(new CategoryBudget(category, from, amount));
        }
    }

    /** "Fill with my typical": the typical month rounded up to the next ₹500 (₹6,240 → ₹6,500); null without one. */
    static BigDecimal roundUpToFill(BigDecimal typical) {
        if (typical == null || typical.signum() <= 0) {
            return null;
        }
        return typical.divide(FILL_STEP, 0, RoundingMode.CEILING).multiply(FILL_STEP).setScale(2, RoundingMode.UNNECESSARY);
    }

    private static Map<String, BigDecimal> orEmpty(Map<String, BigDecimal> m) {
        return m == null ? Map.of() : m;
    }

    private static void validate(List<Change> changes) {
        if (changes == null || changes.isEmpty()) {
            throw new BadRequestException("budgets must list at least one category");
        }
        Set<String> seen = new HashSet<>();
        for (Change change : changes) {
            String category = change.category();
            if (!Categories.isValid(category)) {
                throw new UnprocessableException("unknown category '" + category + "'");
            }
            if (!seen.add(category)) {
                throw new BadRequestException("category '" + category + "' is listed twice");
            }
            BigDecimal amount = change.budget();
            if (amount == null) {
                continue;
            }
            if (amount.signum() <= 0) {
                throw new UnprocessableException(category + ": a budget must be more than zero "
                        + "(leave it empty to remove the budget)");
            }
            if (amount.stripTrailingZeros().scale() > 2) {
                throw new UnprocessableException(category + ": at most 2 decimal places");
            }
            if (amount.compareTo(MAX_BUDGET) > 0) {
                throw new UnprocessableException(category + ": budget is too large");
            }
        }
    }

    private Map<String, CategoryBudget> activeOn(LocalDate date) {
        return budgets.activeOn(date).stream()
                .collect(Collectors.toMap(CategoryBudget::getCategory, Function.identity()));
    }
}
