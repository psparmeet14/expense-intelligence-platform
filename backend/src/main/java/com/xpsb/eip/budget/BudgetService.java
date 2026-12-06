package com.xpsb.eip.budget;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.service.BadRequestException;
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

    private final CategoryBudgetRepository budgets;
    private final Clock clock;

    @Autowired
    public BudgetService(CategoryBudgetRepository budgets) {
        this(budgets, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public BudgetService(CategoryBudgetRepository budgets, Clock clock) {
        this.budgets = budgets;
        this.clock = clock;
    }

    /** One row per category, in taxonomy order; {@code budget}/{@code since} null = no budget. */
    public record Setting(String category, GoalType goalType, BigDecimal budget, LocalDate since) {}

    public record Settings(YearMonth month, List<Setting> items) {}

    /** {@code budget} null removes the category's budget from this month on. */
    public record Change(String category, BigDecimal budget) {}

    @Transactional(readOnly = true)
    public Settings current() {
        YearMonth month = YearMonth.now(clock);
        Map<String, CategoryBudget> active = activeOn(month.atDay(1));
        List<Setting> items = Categories.ALL.stream()
                .map(category -> {
                    CategoryBudget b = active.get(category);
                    return new Setting(category, GoalType.forCategory(category),
                            b == null ? null : b.getMonthlyBudget(), b == null ? null : b.getEffectiveFrom());
                })
                .toList();
        return new Settings(month, items);
    }

    /** All-or-nothing: every change is validated before the first write. */
    @Transactional
    public Settings update(List<Change> changes) {
        validate(changes);
        LocalDate from = YearMonth.now(clock).atDay(1);
        Map<String, CategoryBudget> active = activeOn(from);
        for (Change change : changes) {
            BigDecimal amount = change.budget() == null ? null : change.budget().setScale(2, RoundingMode.UNNECESSARY);
            apply(change.category(), amount, active.get(change.category()), from);
        }
        budgets.flush();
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
