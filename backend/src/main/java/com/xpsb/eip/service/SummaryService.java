package com.xpsb.eip.service;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.BudgetStatus;
import com.xpsb.eip.domain.CategoryBudget;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.repository.CategoryBudgetRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.repository.projection.CategoryTotal;
import com.xpsb.eip.repository.projection.MonthFlowTotal;
import com.xpsb.eip.repository.projection.SubcategoryTotal;
import com.xpsb.eip.service.model.Attention;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.service.model.CategoryAverages;
import com.xpsb.eip.service.model.CategorySummary;
import com.xpsb.eip.service.model.CategoryTotals;
import com.xpsb.eip.service.model.Freshness;
import com.xpsb.eip.service.model.ProjectionMeta;
import com.xpsb.eip.service.model.SubcategorySummary;
import com.xpsb.eip.service.model.TrendPoint;
import com.xpsb.eip.setaside.SetAsideService;
import java.util.ArrayList;
import java.util.Collections;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The only home of business math (spec §1 hybrid split): repositories hand us
 * set-based aggregates; this class layers meaning — deltas, %used, status.
 * No aggregation happens in the controller or the React client.
 */
@Service
@Transactional(readOnly = true)
public class SummaryService {

    /**
     * Run-rate fixed/variable classification (spec §1.1 §3): a service config set
     * like the goal types in {@link GoalType#forCategory}, no schema column. FIXED categories land as a
     * lump on known dates (rent, investment, monthly bills, utilities) → projected
     * at their full recorded amount, never extrapolated. Everything else is VARIABLE
     * → the to-date pace is extrapolated to month-end. One line to tune.
     */
    // Home (Phase 12): household support lands as one monthly payment like Rent — extrapolating
    // a day-1 lump from the to-date pace would project it at ~5× its size by day 6.
    private static final Set<String> FIXED_CATEGORIES = Categories.FIXED;

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final TransactionRepository transactions;
    private final CategoryBudgetRepository budgets;
    private final SetAsideService setAsides;      // null: no set-asides (tests of the run-rate alone)
    private final Clock clock;

    @Autowired
    public SummaryService(TransactionRepository transactions, CategoryBudgetRepository budgets, SetAsideService setAsides) {
        this(transactions, budgets, setAsides, Clock.systemDefaultZone());
    }

    /** For tests of the views alone: no set-asides, the system clock. */
    public SummaryService(TransactionRepository transactions, CategoryBudgetRepository budgets) {
        this(transactions, budgets, null, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic run-rate tests, without set-asides. */
    public SummaryService(TransactionRepository transactions, CategoryBudgetRepository budgets, Clock clock) {
        this(transactions, budgets, null, clock);
    }

    public SummaryService(TransactionRepository transactions, CategoryBudgetRepository budgets,
                          SetAsideService setAsides, Clock clock) {
        this.transactions = transactions;
        this.budgets = budgets;
        this.setAsides = setAsides;
        this.clock = clock;
    }

    /** The current month by the server's clock. */
    public YearMonth currentMonth() {
        return YearMonth.now(clock);
    }

    /**
     * Months with data, plus the current month even before anything is recorded in it — the
     * Overview opens there, which is where "behind" is shown (Phase 13.1 review fix). Future
     * months with pre-filled rows stay. Ascending.
     */
    public List<String> months() {
        List<String> months = transactions.months();
        String current = YearMonth.now(clock).toString();
        if (months.contains(current)) {
            return months;
        }
        List<String> withCurrent = new ArrayList<>(months);
        withCurrent.add(current);
        Collections.sort(withCurrent);
        return withCurrent;
    }

    /**
     * Month-level run-rate context (spec §1.1). partialMonth is true only for the
     * current calendar month (server clock); daysInMonth is the real calendar length.
     * Complete month → fully elapsed.
     *
     * <p>Current month (Phase 13.1): measured to {@code asOf} — today, or the last entry when
     * the data is behind ({@link Freshness}). daysElapsed is asOf's day of the month, 0 when
     * the last entry is before this month (the projection guard then returns actual).
     */
    public ProjectionMeta projectionMeta(YearMonth month) {
        int daysInMonth = month.lengthOfMonth();
        if (!month.equals(YearMonth.now(clock))) {
            return new ProjectionMeta(false, daysInMonth, daysInMonth);
        }
        LocalDate today = LocalDate.now(clock);
        Freshness f = Freshness.of(today, transactions.lastEntryOnOrBefore(today));
        int daysElapsed = YearMonth.from(f.asOf()).equals(month) ? f.asOf().getDayOfMonth() : 0;
        return new ProjectionMeta(true, daysElapsed, daysInMonth, f.asOf(), f.lastEntry(), f.behindDays(), f.behind());
    }

    /**
     * View: budget vs actual for one month. Only budgeted categories appear
     * (unbudgeted Utilities/Home/Rent are omitted, spec §3); a budgeted
     * category with no transactions still appears with actual = 0.
     * Ordered: what needs attention first ({@link Attention}), then caps by budget descending, targets
     * (Investment) last.
     *
     * For the in-progress month, {@code actual} is actual-to-date and each item
     * carries a committed-aware month-end projection (spec §1.1); complete months
     * are unchanged (projection == actual).
     */
    public List<BudgetVsActualItem> budgetVsActual(YearMonth month) {
        ProjectionMeta meta = projectionMeta(month);
        List<CategoryBudget> active = budgets.activeOn(month.atDay(1));

        Map<String, BigDecimal> fullMonth = totalsByCategory(
                transactions.categoryTotalsForMonth(format(month)));
        // Complete month: to-date == full month, so skip the extra query.
        Map<String, BigDecimal> toDate = meta.partialMonth()
                ? totalsByCategory(transactions.categoryTotalsToDate(format(month), meta.asOf()))
                : fullMonth;

        // Phase 13.3 review: what set-asides paid was planned for, so it stays out of every
        // budget comparison — the bars, the warnings, the afford check's category room.
        Map<String, BigDecimal> covered = setAsides == null ? Map.of() : setAsides.month(month).drawsByCategory();

        return active.stream()
                .map(b -> toItem(b, toDate, fullMonth, covered, meta))
                .sorted(Comparator
                        .comparing((BudgetVsActualItem i) -> Attention.of(i, meta.partialMonth()))
                        .thenComparing(i -> i.goalType() == GoalType.TARGET)
                        .thenComparing(BudgetVsActualItem::budget, Comparator.reverseOrder()))
                .toList();
    }

    private static Map<String, BigDecimal> totalsByCategory(List<CategoryTotal> rows) {
        return rows.stream().collect(Collectors.toMap(CategoryTotal::getCategory, CategoryTotal::getTotal));
    }

    private BudgetVsActualItem toItem(CategoryBudget budget, Map<String, BigDecimal> toDate,
                                      Map<String, BigDecimal> fullMonth, Map<String, BigDecimal> covered,
                                      ProjectionMeta meta) {
        String category = budget.getCategory();
        BigDecimal budgeted = budget.getMonthlyBudget();
        GoalType goalType = goalTypeOf(category);

        BigDecimal fromSetAsides = covered.getOrDefault(category, BigDecimal.ZERO);
        BigDecimal actual = toDate.getOrDefault(category, BigDecimal.ZERO)            // actual-to-date
                .subtract(fromSetAsides).max(BigDecimal.ZERO);
        BigDecimal recordedFullMonth = fullMonth.getOrDefault(category, BigDecimal.ZERO)
                .subtract(fromSetAsides).max(BigDecimal.ZERO);

        // delta: negative = bad in both regimes (see BudgetVsActualItem docs)
        BigDecimal delta = goalType == GoalType.CAP
                ? budgeted.subtract(actual)
                : actual.subtract(budgeted);

        BigDecimal projected = project(category, actual, recordedFullMonth, meta);

        return new BudgetVsActualItem(category, scale2(budgeted), scale2(actual), scale2(delta),
                pct(actual, budgeted), goalType, statusOf(goalType, actual, budgeted),
                scale2(projected), pct(projected, budgeted), statusOf(goalType, projected, budgeted),
                scale2(fromSetAsides));
    }

    /**
     * Committed-aware month-end projection (spec §1.1 §1). Complete month → actual.
     * FIXED category → its full recorded amount (pre-filled future rows counted at
     * face value, never extrapolated). VARIABLE → to-date pace × month length.
     *
     * The daysElapsed=0 divide guard (spec §6) is reached when the data is behind and
     * nothing is recorded yet this month (Phase 13.1); package-private so it is also
     * unit-testable directly.
     */
    BigDecimal project(String category, BigDecimal actualToDate,
                       BigDecimal recordedFullMonth, ProjectionMeta meta) {
        if (!meta.partialMonth()) {
            return actualToDate;                       // finished month: no run-rate
        }
        if (FIXED_CATEGORIES.contains(category)) {
            return recordedFullMonth;                  // committed, at face value
        }
        if (meta.daysElapsed() <= 0) {
            return actualToDate;                       // guard: too early to extrapolate
        }
        return actualToDate.multiply(BigDecimal.valueOf(meta.daysInMonth()))
                .divide(BigDecimal.valueOf(meta.daysElapsed()), 2, RoundingMode.HALF_UP);
    }

    private static BudgetStatus statusOf(GoalType goalType, BigDecimal value, BigDecimal budget) {
        return switch (goalType) {
            case CAP -> value.compareTo(budget) <= 0 ? BudgetStatus.UNDER : BudgetStatus.OVER;
            case TARGET -> value.compareTo(budget) >= 0 ? BudgetStatus.MET : BudgetStatus.SHORT;
        };
    }

    GoalType goalTypeOf(String category) {
        return GoalType.forCategory(category);
    }

    boolean isFixed(String category) {
        return FIXED_CATEGORIES.contains(category);
    }

    /**
     * View: category breakdown for one month, expense flow only — Investment
     * never appears here (spec §1). pctOfTotal is service math, not SQL.
     * Items ordered by total descending.
     */
    public CategorySummary byCategory(YearMonth month) {
        List<CategoryTotal> totals = transactions.expenseTotalsForMonth(format(month));

        BigDecimal totalSpent = totals.stream()
                .map(CategoryTotal::getTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<CategorySummary.Item> items = totals.stream()
                .sorted(Comparator.comparing(CategoryTotal::getTotal, Comparator.reverseOrder()))
                .map(t -> new CategorySummary.Item(
                        t.getCategory(), scale2(t.getTotal()), t.getTxnCount(),
                        pct(t.getTotal(), totalSpent)))
                .toList();

        return new CategorySummary(scale2(totalSpent), items);
    }

    /**
     * View: subcategory split within one (month, category) — Phase 2.5. The repository
     * already buckets untrusted labels (pending/rejected/never-enriched) to null; this
     * layers the share math and ordering: total desc, the "(uncategorized)" null bucket
     * always last. {@code txnType} null/blank = all flows, same semantics as the
     * drill-down. Zero-total months yield pct 0 (never a divide-by-zero).
     */
    public SubcategorySummary bySubcategory(YearMonth month, String category, String txnType) {
        if (category == null || category.isBlank()) {
            throw new BadRequestException("category must not be blank");
        }
        List<SubcategoryTotal> totals = (txnType == null || txnType.isBlank())
                ? transactions.subcategoryTotalsForMonth(format(month), category)
                : transactions.subcategoryTotalsForMonth(format(month), category, txnType);

        BigDecimal categoryTotal = totals.stream()
                .map(SubcategoryTotal::getTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<SubcategorySummary.Item> items = totals.stream()
                .sorted(Comparator
                        // null bucket last regardless of size…
                        .comparing((SubcategoryTotal t) -> t.getSubcategory() == null)
                        // …then biggest first
                        .thenComparing(SubcategoryTotal::getTotal, Comparator.reverseOrder()))
                .map(t -> new SubcategorySummary.Item(
                        t.getSubcategory(), scale2(t.getTotal()), t.getTxnCount(),
                        pct(t.getTotal(), categoryTotal)))
                .toList();

        return new SubcategorySummary(scale2(categoryTotal), items);
    }

    /**
     * View: spending trend. Pivots the repository's (month, flow) rows into
     * one point per month; a month missing a flow contributes 0.00 for it.
     */
    public List<TrendPoint> trend(YearMonth from, YearMonth to) {
        if (from.isAfter(to)) {
            throw new InvalidDateRangeException("'from' must not be after 'to'");
        }

        Map<String, Map<String, BigDecimal>> byMonth = new java.util.TreeMap<>();
        for (MonthFlowTotal row : transactions.monthFlowTotals(format(from), format(to))) {
            byMonth.computeIfAbsent(row.getYm(), k -> new java.util.HashMap<>())
                    .put(row.getFlow(), row.getTotal());
        }

        return byMonth.entrySet().stream()
                .map(e -> new TrendPoint(
                        e.getKey(),
                        scale2(e.getValue().getOrDefault("expense", BigDecimal.ZERO)),
                        scale2(e.getValue().getOrDefault("investment", BigDecimal.ZERO))))
                .toList();
    }

    /**
     * View: per-category monthly averages over COMPLETE months (Phase 3.2). The in-progress
     * month is excluded (and named) — a partial month drags every mean down. Two windows:
     * trailing-12 (headline) and all-time (drift baseline). Each category's series is
     * zero-filled across every calendar month in the window (a zero-spend month is a real
     * data point), then reduced to mean + median. Investment is taken from its own flow and
     * returned separately — it's a target to raise, not a cost to cut.
     */
    public CategoryAverages categoryAverages() {
        YearMonth current = YearMonth.now(clock);
        List<YearMonth> dataMonths = transactions.months().stream().map(YearMonth::parse).toList();
        List<YearMonth> complete = dataMonths.stream().filter(m -> m.isBefore(current)).sorted().toList();
        String excludedPartial = dataMonths.stream().anyMatch(m -> !m.isBefore(current))
                ? current.toString() : null;

        Map<String, BigDecimal> budgetByCat = budgets.activeOn(current.atDay(1)).stream()
                .collect(Collectors.toMap(CategoryBudget::getCategory, CategoryBudget::getMonthlyBudget));

        if (complete.isEmpty()) {                       // only the partial month has data (theoretical)
            CategoryAverages.Window empty = new CategoryAverages.Window(null, null, 0);
            return new CategoryAverages(empty, empty, excludedPartial, List.of(),
                    zeroItem("Investment", budgetByCat.get("Investment")));
        }

        YearMonth from = complete.get(0);
        YearMonth to = complete.get(complete.size() - 1);
        List<YearMonth> calAll = monthsInclusive(from, to);
        YearMonth from12 = to.minusMonths(11).isBefore(from) ? from : to.minusMonths(11);
        List<YearMonth> cal12 = monthsInclusive(from12, to);

        var windowAll = new CategoryAverages.Window(from.toString(), to.toString(), calAll.size());
        var window12 = new CategoryAverages.Window(from12.toString(), to.toString(), cal12.size());

        Map<String, Map<String, BigDecimal>> expense =
                pivotByCategory(transactions.categoryMonthTotals("expense", from.toString(), to.toString()));
        List<CategoryAverages.Item> categories = Categories.ALL.stream()
                .filter(c -> !c.equals("Investment"))
                .map(c -> averageItem(c, expense.getOrDefault(c, Map.of()), calAll, cal12, budgetByCat.get(c)))
                .sorted(Comparator.comparing(CategoryAverages.Item::avg12, Comparator.reverseOrder()))
                .toList();

        Map<String, Map<String, BigDecimal>> investmentFlow =
                pivotByCategory(transactions.categoryMonthTotals("investment", from.toString(), to.toString()));
        CategoryAverages.Item investment = averageItem("Investment",
                investmentFlow.getOrDefault("Investment", Map.of()), calAll, cal12, budgetByCat.get("Investment"));

        return new CategoryAverages(window12, windowAll, excludedPartial, categories, investment);
    }

    /**
     * Cross-category total over a scope (Phase 4.1 sum_categories). Expense flow only —
     * Investment is a category error here (not summable with consumption) → 422; an unknown
     * category → 422 naming it. The breakdown preserves the requested order, with 0.00 for
     * categories absent in the range (an empty range is a valid 0.00, not an error); grandTotal
     * is their sum. The sum is done HERE, in tested Java, so the NL layer never adds numbers.
     */
    public CategoryTotals categoryTotals(List<String> categories, YearMonth from, YearMonth to, boolean singleMonth) {
        List<String> requested = (categories == null ? List.<String>of() : categories).stream()
                .filter(c -> c != null).map(String::trim).filter(c -> !c.isEmpty()).distinct().toList();
        if (requested.isEmpty()) {
            throw new BadRequestException("at least one category is required");
        }
        for (String c : requested) {
            if (c.equals("Investment")) {
                throw new UnprocessableException("Investment is tracked separately; ask for it on its own");
            }
            if (!Categories.isValid(c)) {
                throw new UnprocessableException("unknown category: '" + c + "'");
            }
        }

        Map<String, BigDecimal> totals = transactions
                .expenseTotalsForCategoriesInRange(requested, format(from), format(to)).stream()
                .collect(Collectors.toMap(CategoryTotal::getCategory, CategoryTotal::getTotal));

        List<CategoryTotals.Line> breakdown = requested.stream()
                .map(c -> new CategoryTotals.Line(c, scale2(totals.getOrDefault(c, BigDecimal.ZERO))))
                .toList();
        BigDecimal grand = breakdown.stream()
                .map(CategoryTotals.Line::total).reduce(BigDecimal.ZERO, BigDecimal::add);

        CategoryTotals.Scope scope = singleMonth
                ? new CategoryTotals.Scope(format(from), null, null)
                : new CategoryTotals.Scope(null, format(from), format(to));
        return new CategoryTotals(scope, "expense", breakdown, scale2(grand));
    }

    private static CategoryAverages.Item averageItem(String category, Map<String, BigDecimal> byMonth,
                                                     List<YearMonth> calAll, List<YearMonth> cal12, BigDecimal budget) {
        List<BigDecimal> all = series(byMonth, calAll);
        List<BigDecimal> last12 = series(byMonth, cal12);
        BigDecimal avg12 = mean(last12);
        int activeMonths12 = (int) last12.stream().filter(v -> v.signum() > 0).count();
        // (avg12 − budget)/budget × 100 — a delta%, so negative when under budget; null if unbudgeted.
        BigDecimal pct = (budget == null || budget.signum() == 0) ? null
                : avg12.subtract(budget).multiply(HUNDRED).divide(budget, 1, RoundingMode.HALF_UP);
        return new CategoryAverages.Item(category, avg12, median(last12), mean(all), median(all),
                budget == null ? null : scale2(budget), pct, activeMonths12);
    }

    private static CategoryAverages.Item zeroItem(String category, BigDecimal budget) {
        BigDecimal z = scale2(BigDecimal.ZERO);
        return new CategoryAverages.Item(category, z, z, z, z,
                budget == null ? null : scale2(budget), null, 0);
    }

    /** category -> (ym -> total), from the flat (ym, category, total) projection rows. */
    private static Map<String, Map<String, BigDecimal>> pivotByCategory(List<CategoryMonthTotal> rows) {
        Map<String, Map<String, BigDecimal>> out = new java.util.HashMap<>();
        for (CategoryMonthTotal r : rows) {
            out.computeIfAbsent(r.getCategory(), k -> new java.util.HashMap<>()).put(r.getYm(), r.getTotal());
        }
        return out;
    }

    /** Zero-filled monthly series over the given calendar months (a zero-spend month counts). */
    private static List<BigDecimal> series(Map<String, BigDecimal> byMonth, List<YearMonth> calendar) {
        return calendar.stream().map(m -> byMonth.getOrDefault(m.toString(), BigDecimal.ZERO)).toList();
    }

    private static List<YearMonth> monthsInclusive(YearMonth from, YearMonth to) {
        List<YearMonth> out = new java.util.ArrayList<>();
        for (YearMonth m = from; !m.isAfter(to); m = m.plusMonths(1)) {
            out.add(m);
        }
        return out;
    }

    private static BigDecimal mean(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return scale2(BigDecimal.ZERO);
        }
        BigDecimal sum = values.stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(values.size()), 2, RoundingMode.HALF_UP);
    }

    /** Median; even count = mean of the two middle values, HALF_UP to 2dp (spec §45). */
    private static BigDecimal median(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return scale2(BigDecimal.ZERO);
        }
        List<BigDecimal> sorted = values.stream().sorted().toList();
        int n = sorted.size();
        if (n % 2 == 1) {
            return scale2(sorted.get(n / 2));
        }
        return sorted.get(n / 2 - 1).add(sorted.get(n / 2)).divide(BigDecimal.valueOf(2), 2, RoundingMode.HALF_UP);
    }

    /** actual / budget as a percentage, 1 decimal place (e.g. 107.6). */
    private static BigDecimal pct(BigDecimal part, BigDecimal whole) {
        if (whole.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return part.multiply(HUNDRED).divide(whole, 1, RoundingMode.HALF_UP);
    }

    private static BigDecimal scale2(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    private static String format(YearMonth month) {
        return "%04d-%02d".formatted(month.getYear(), month.getMonthValue());
    }
}
