package com.xpsb.eip.advisor;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.domain.GoalType;
import com.xpsb.eip.domain.UserProfile;
import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.repository.projection.CategoryMonthTotal;
import com.xpsb.eip.repository.projection.CategorySubMonthTotal;
import com.xpsb.eip.salary.SalaryService;
import com.xpsb.eip.service.Rupees;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.model.Attention;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.service.model.CategoryAverages;
import com.xpsb.eip.service.model.ProjectionMeta;
import com.xpsb.eip.service.model.SubcategorySummary;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Phase 7 — the grounded advice engine. Pure Java: it COMPOSES {@link SummaryService}'s
 * tested aggregation plus the profile + nature classifier, and computes every verdict
 * itself. The LLM (via AdvisorTools) only narrates what this returns. No LLM dependency,
 * so it always boots and is fully unit-testable with an injected {@link Clock}.
 *
 * <p>Locked design: investments count as savings; the essential baseline is a trailing
 * 6-month average. The afford check (Phase 13.3) judges a purchase against flexible money left
 * this month — salary − commitments − set-asides − everyday spending − what went above a
 * commitment, the figure Home shows. A chosen set-aside covers what its balance can; POSTPONE when the rest is more than what's left.
 */
@Service
@Transactional(readOnly = true)
public class AdvisorService {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private static final String DISCLAIMER =
            "Guidance from your own recorded data — rules of thumb, not professional financial advice.";

    private final SummaryService summary;
    private final TransactionRepository txns;
    private final UserProfileRepository profiles;
    private final SalaryService salary;
    private final NatureClassifier nature;
    private final AdvisorProps props;
    private final FlexibleMoneyService flexibleMoney;
    private final SetAsideService setAsides;
    private final Clock clock;

    @Autowired
    public AdvisorService(SummaryService summary, TransactionRepository txns, UserProfileRepository profiles,
                          SalaryService salary, NatureClassifier nature, AdvisorProps props,
                          FlexibleMoneyService flexibleMoney, SetAsideService setAsides) {
        this(summary, txns, profiles, salary, nature, props, flexibleMoney, setAsides, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public AdvisorService(SummaryService summary, TransactionRepository txns, UserProfileRepository profiles,
                          SalaryService salary, NatureClassifier nature, AdvisorProps props,
                          FlexibleMoneyService flexibleMoney, SetAsideService setAsides, Clock clock) {
        this.summary = summary;
        this.txns = txns;
        this.profiles = profiles;
        this.salary = salary;
        this.nature = nature;
        this.props = props;
        this.flexibleMoney = flexibleMoney;
        this.setAsides = setAsides;
        this.clock = clock;
    }

    // ----------------------------------------------------------------- affordability

    public AffordabilityVerdict affordability(BigDecimal amount, String category) {
        return affordability(amount, category, null);
    }

    /**
     * "Can I afford it?" on flexible money (Phase 13.3): the room is what's left to spend this
     * month, the same figure Home shows. A chosen set-aside covers what its balance can, and the
     * room is judged against the rest. Bands: Postpone when the rest is more than the room;
     * Stretch when it takes more than {@code stretchShare} of the room or pushes its category past
     * its budget; otherwise Comfortable — and Comfortable outright when the set-aside covers it all.
     */
    public AffordabilityVerdict affordability(BigDecimal amount, String category, Long setAsideId) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be a positive number");
        }
        String cat = blankToNull(category);
        if (cat != null && !Categories.isValid(cat)) {
            throw new IllegalArgumentException("unknown category: '" + cat + "' — valid: " + Categories.ALL);
        }
        SetAsideService.Item chosen = null;
        List<SetAsideService.Item> listed = setAsides.overview().items();
        if (setAsideId != null) {
            chosen = listed.stream().filter(i -> i.id().equals(setAsideId)).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("no set-aside " + setAsideId + " to pay from"));
        }

        FlexibleMoneyService.FlexibleMonth f = flexibleMoney.current();
        if (!f.ready()) {
            String missing = f.salary() == null ? "your salary" : "your monthly commitments";
            return new AffordabilityVerdict(Band.PROFILE_INCOMPLETE, scale2(amount), cat,
                    null, null, null, null, null, null, null, null, null, null, null, scale2(BigDecimal.ZERO),
                    scale2(amount), false, null,
                    null, null, null, 0, scale2(BigDecimal.ZERO), false,
                    "Set " + missing + " on Plan and I can tell you whether this fits. " + DISCLAIMER);
        }

        BigDecimal fromSetAside = chosen == null ? BigDecimal.ZERO : amount.min(chosen.balance().max(BigDecimal.ZERO));
        BigDecimal rest = amount.subtract(fromSetAside);
        BigDecimal roomBefore = f.flexibleLeft();
        BigDecimal roomAfter = roomBefore.subtract(rest);
        BigDecimal perDayAfter = roomAfter.divide(BigDecimal.valueOf(f.daysLeft()), 2, RoundingMode.HALF_UP);

        BigDecimal catBudget = null, catActual = null, catRoom = null;
        if (cat != null) {
            for (BudgetVsActualItem it : summary.budgetVsActual(YearMonth.now(clock))) {
                if (it.category().equals(cat) && it.goalType() == GoalType.CAP) {
                    catBudget = it.budget();
                    catActual = it.actual();
                    catRoom = catBudget.subtract(catActual);
                }
            }
        }

        int similarMonths = 0;
        BigDecimal similarTotal = BigDecimal.ZERO;
        if (cat != null) {
            List<YearMonth> last3 = trailingCompleteMonths(3);
            if (!last3.isEmpty()) {
                for (CategoryMonthTotal r : txns.categoryMonthTotals("expense",
                        fmt(last3.get(0)), fmt(last3.get(last3.size() - 1)))) {
                    if (r.getCategory().equals(cat)) {
                        similarMonths++;
                        similarTotal = similarTotal.add(r.getTotal());
                    }
                }
            }
        }

        boolean covered = rest.signum() == 0;
        boolean fitsRoom = rest.compareTo(roomBefore) <= 0;
        boolean breachesCat = catRoom != null && rest.compareTo(catRoom) > 0;
        boolean eatsMost = roomBefore.signum() > 0
                && rest.compareTo(roomBefore.multiply(BigDecimal.valueOf(props.getStretchShare()))) > 0;
        boolean affordableNextMonth = rest.compareTo(f.flexible()) <= 0;

        Band band;
        if (covered) {
            band = Band.COMFORTABLE;
        } else if (!fitsRoom) {
            band = Band.POSTPONE;
        } else if (breachesCat || eatsMost) {
            band = Band.STRETCH;
        } else {
            band = Band.COMFORTABLE;
        }

        AffordabilityVerdict.SetAsideRef couldCover = null;
        if (chosen == null && band == Band.POSTPONE) {
            couldCover = listed.stream()
                    .filter(i -> i.balance().compareTo(amount) >= 0)
                    .min(java.util.Comparator.comparing(SetAsideService.Item::balance))
                    .map(AdvisorService::ref).orElse(null);
        }

        return new AffordabilityVerdict(band, scale2(amount), cat,
                scale2(f.salary()), f.commitments(), f.setAsides(), f.flexible(), f.everydaySpent(), f.overCommitments(),
                scale2(roomBefore), scale2(roomAfter), f.daysLeft(), perDayAfter,
                chosen == null ? null : ref(chosen), scale2(fromSetAside), scale2(rest), covered, couldCover,
                catBudget == null ? null : scale2(catBudget),
                catActual == null ? null : scale2(catActual),
                catRoom == null ? null : scale2(catRoom),
                similarMonths, scale2(similarTotal), affordableNextMonth,
                affordabilityNote(band, cat, breachesCat, affordableNextMonth, covered ? chosen : null, couldCover));
    }

    /** The set-aside named {@code name} (any case), for Ask's affordability tool. */
    public Long setAsideIdNamed(String name) {
        List<SetAsideService.Item> listed = setAsides.overview().items();
        return listed.stream().filter(i -> i.name().equalsIgnoreCase(name.strip())).map(SetAsideService.Item::id)
                .findFirst().orElseThrow(() -> new IllegalArgumentException("no set-aside named '" + name + "' — "
                        + (listed.isEmpty() ? "there are none" : "there are: "
                        + listed.stream().map(SetAsideService.Item::name).toList())));
    }

    private static AffordabilityVerdict.SetAsideRef ref(SetAsideService.Item i) {
        return new AffordabilityVerdict.SetAsideRef(i.id(), i.name(), i.balance());
    }

    /** Words only: no salary-derived amounts, so the note can show while salary figures are hidden. */
    private String affordabilityNote(Band band, String cat, boolean breachesCat, boolean nextMonth,
                                     SetAsideService.Item coveredBy, AffordabilityVerdict.SetAsideRef couldCover) {
        String head = switch (band) {
            case COMFORTABLE -> coveredBy != null
                    ? "Comfortable — your " + coveredBy.name() + " set-aside covers it."
                    : "Comfortable — this fits within what's left to spend this month.";
            case STRETCH -> "Affordable, but tight" + (breachesCat ? " and it pushes " + cat + " past its budget" : "") + ".";
            case POSTPONE -> "Hold off — this is more than what's left to spend this month."
                    + (nextMonth ? " A fresh month's flexible money would cover it, so it fits from the 1st." : "")
                    + (couldCover == null ? "" : " Your " + couldCover.name() + " set-aside could cover it.");
            case PROFILE_INCOMPLETE -> "";
        };
        return head + " " + DISCLAIMER;
    }

    // ----------------------------------------------------------------- savings health

    public SavingsHealth savingsHealth() {
        UserProfile p = profile();
        BigDecimal targetPct = p.getSavingsTargetPct();
        Integer age = p.getBirthYear() == null ? null : LocalDate.now(clock).getYear() - p.getBirthYear();
        String bracket = ageBracket(age);
        BigDecimal benchmark = age == null ? null : benchmarkRatePct(age);
        BigDecimal essentialAvg = essentialAvgMonthly();

        BigDecimal income = resolvedMonthlyIncome();
        if (income == null) {
            return new SavingsHealth(false, null, null, null, null, targetPct, age, bracket, benchmark,
                    essentialAvg, null,
                    "Add your monthly income in the profile to see your savings rate. " + DISCLAIMER);
        }

        // The rate and the figures reported with it come from the same months, so they reconcile
        // (rate = 1 − avg spent ÷ avg salary) for the Ask tool as well as on screen.
        Kept kept = keptRate(trailingCompleteMonths(props.getSavingsWindowMonths()));
        BigDecimal incomeUsed;
        BigDecimal avgExpense;
        BigDecimal ratePct;
        Integer windowMonths;
        if (kept != null) {
            incomeUsed = kept.avgSalary();
            avgExpense = kept.avgSpent();
            ratePct = kept.ratePct();
            windowMonths = kept.months();
        } else {
            // No complete month has a salary on record (income-row fallback, or no history yet):
            // today's income against the average month — no window to claim.
            incomeUsed = scale2(income);
            avgExpense = avgMonthlyExpense();
            BigDecimal savings = income.subtract(avgExpense);
            ratePct = income.signum() == 0 ? BigDecimal.ZERO
                    : savings.multiply(HUNDRED).divide(income, 1, RoundingMode.HALF_UP);
            windowMonths = null;
        }
        BigDecimal emergencyMonths = (p.getLiquidSavings() != null && essentialAvg.signum() > 0)
                ? p.getLiquidSavings().divide(essentialAvg, 1, RoundingMode.HALF_UP) : null;

        String note = (bracket == null ? "" : "A common guideline for someone " + bracket
                + " is saving around " + benchmark.stripTrailingZeros().toPlainString() + "% of income. ")
                + "Investments count toward this rate. " + DISCLAIMER;

        return new SavingsHealth(true, incomeUsed, avgExpense, ratePct, windowMonths, targetPct, age, bracket, benchmark,
                essentialAvg, emergencyMonths, note);
    }

    /** Share of salary kept, the months it covers, and the average salary and spend behind it. */
    private record Kept(BigDecimal ratePct, int months, BigDecimal avgSalary, BigDecimal avgSpent) {}

    /**
     * Share of salary kept over the given complete months: Σ(salary − spent) ÷ Σ salary, each
     * month with its own salary (a raise doesn't rewrite earlier months). Investments count as
     * kept. Months without a salary are skipped (and not counted); null when none has one.
     */
    private Kept keptRate(List<YearMonth> months) {
        if (months.isEmpty()) {
            return null;
        }
        Map<String, BigDecimal> spentByMonth = new LinkedHashMap<>();
        for (CategoryMonthTotal r : txns.categoryMonthTotals("expense",
                fmt(months.get(0)), fmt(months.get(months.size() - 1)))) {
            spentByMonth.merge(r.getYm(), r.getTotal(), BigDecimal::add);
        }
        BigDecimal paid = BigDecimal.ZERO;
        BigDecimal spent = BigDecimal.ZERO;
        int counted = 0;
        for (YearMonth m : months) {
            BigDecimal pay = salary.salaryFor(m);
            if (pay != null) {
                paid = paid.add(pay);
                spent = spent.add(spentByMonth.getOrDefault(fmt(m), BigDecimal.ZERO));
                counted++;
            }
        }
        if (paid.signum() == 0) {
            return null;
        }
        BigDecimal n = BigDecimal.valueOf(counted);
        return new Kept(paid.subtract(spent).multiply(HUNDRED).divide(paid, 1, RoundingMode.HALF_UP), counted,
                paid.divide(n, 2, RoundingMode.HALF_UP), spent.divide(n, 2, RoundingMode.HALF_UP));
    }

    // ----------------------------------------------------------------- budget health

    public BudgetHealth budgetHealth(YearMonth month) {
        YearMonth ym = month == null ? YearMonth.now(clock) : month;
        ProjectionMeta meta = summary.projectionMeta(ym);
        Map<String, BigDecimal> typical = avg12ByCategory();

        List<BudgetHealth.CategoryStatus> categories = new ArrayList<>();
        for (BudgetVsActualItem it : summary.budgetVsActual(ym)) {
            String status = (meta.partialMonth() ? it.projectedStatus() : it.status()).name();
            BigDecimal typicalAvg = typical.get(it.category());
            BigDecimal driftPct = (typicalAvg != null && typicalAvg.signum() > 0)
                    ? it.actual().subtract(typicalAvg).multiply(HUNDRED).divide(typicalAvg, 1, RoundingMode.HALF_UP)
                    : null;
            List<BudgetHealth.TopContributor> top = List.of();
            if ("OVER".equals(status)) {
                top = topContributors(ym, it.category());
            }
            categories.add(new BudgetHealth.CategoryStatus(it.category(), status,
                    it.actual(), it.budget(), it.projectedActual(),
                    typicalAvg == null ? null : scale2(typicalAvg), driftPct, top));
        }
        return new BudgetHealth(ym.toString(), categories, DISCLAIMER);
    }

    private List<BudgetHealth.TopContributor> topContributors(YearMonth ym, String category) {
        SubcategorySummary sub = summary.bySubcategory(ym, category, "expense");
        return sub.items().stream()
                .filter(i -> i.subcategory() != null)
                .limit(2)
                .map(i -> new BudgetHealth.TopContributor(i.subcategory(), i.total()))
                .toList();
    }

    // ----------------------------------------------------------------- spending recap

    public SpendingRecap spendingRecap(int months, String natureFilter) {
        int n = months > 0 ? months : 6;
        List<YearMonth> ms = trailingCompleteMonths(n);
        String filter = blankToNull(natureFilter);
        if (ms.isEmpty()) {
            return new SpendingRecap(n, null, null, scale2(BigDecimal.ZERO), scale2(BigDecimal.ZERO),
                    List.of(), "No complete months of data yet. " + DISCLAIMER);
        }

        Map<String, BigDecimal> byCatNature = new LinkedHashMap<>();
        BigDecimal essential = BigDecimal.ZERO, discretionary = BigDecimal.ZERO;
        for (CategorySubMonthTotal r : txns.expenseByNatureInRange(fmt(ms.get(0)), fmt(ms.get(ms.size() - 1)))) {
            String nat = nature.natureOf(r.getCategory(), r.getSubcategory());
            if (NatureClassifier.ESSENTIAL.equals(nat)) {
                essential = essential.add(r.getTotal());
            } else {
                discretionary = discretionary.add(r.getTotal());
            }
            byCatNature.merge(r.getCategory() + "|" + nat, r.getTotal(), BigDecimal::add);
        }

        List<SpendingRecap.CategoryNatureTotal> byCategory = byCatNature.entrySet().stream()
                .map(e -> {
                    String[] parts = e.getKey().split("\\|", 2);
                    return new SpendingRecap.CategoryNatureTotal(parts[0], parts[1], scale2(e.getValue()));
                })
                .filter(c -> filter == null || filter.equals(c.nature()))
                .sorted((a, b) -> b.total().compareTo(a.total()))
                .toList();

        return new SpendingRecap(n, ms.get(0).toString(), ms.get(ms.size() - 1).toString(),
                scale2(essential), scale2(discretionary), byCategory,
                "Essential vs discretionary over the last " + n + " complete months. " + DISCLAIMER);
    }

    // ----------------------------------------------------------------- monthly insights

    public List<Insight> monthlyInsights(YearMonth month) {
        YearMonth ym = month == null ? YearMonth.now(clock) : month;
        ProjectionMeta meta = summary.projectionMeta(ym);
        Map<String, BigDecimal> typical = avg12ByCategory();
        List<Insight> out = new ArrayList<>();

        for (BudgetVsActualItem it : summary.budgetVsActual(ym)) {
            if (it.goalType() != GoalType.CAP) {
                continue;
            }
            Attention attention = Attention.of(it, meta.partialMonth());
            if (attention != Attention.NONE) {
                boolean over = attention == Attention.OVER;          // already, not just at this pace
                out.add(new Insight("BUDGET_BREACH", "alert", breachTitle(it, over, meta.partialMonth()),
                        breachFigures(it, over)));
            } else {
                BigDecimal typicalAvg = typical.get(it.category());
                if (typicalAvg != null && typicalAvg.signum() > 0) {
                    BigDecimal ceiling = typicalAvg.multiply(BigDecimal.valueOf(1 + props.getDriftThreshold()));
                    if (it.actual().compareTo(ceiling) > 0) {
                        BigDecimal driftPct = it.actual().subtract(typicalAvg).multiply(HUNDRED)
                                .divide(typicalAvg, 0, RoundingMode.HALF_UP);
                        // "Typical month" is the Budgets page's figure; this baseline is the average.
                        out.add(new Insight("DRIFT", "warn",
                                it.category() + " is running " + plain(driftPct) + "% above your 12-month average "
                                        + Rupees.of(typicalAvg.setScale(0, RoundingMode.HALF_UP)),
                                Map.of("category", it.category(), "actual", it.actual(),
                                        "avg12", scale2(typicalAvg), "driftPct", driftPct)));
                    }
                }
            }
        }

        detectSubscriptionCreep().ifPresent(out::add);

        SavingsHealth sh = savingsHealth();
        if (sh.profileComplete() && sh.actualSavingsRatePct().compareTo(sh.targetSavingsRatePct()) < 0) {
            // To one decimal, as the Advisor tile shows it: rounding 19.6% to a whole number
            // would read as meeting a 20% target.
            String keptPct = plain(sh.actualSavingsRatePct());
            String rest = "% of your salary (investments included); your target is " + plain(sh.targetSavingsRatePct()) + "%.";
            out.add(new Insight("SAVINGS_GAP", "warn",
                    sh.windowMonths() == null
                            ? "You keep about " + keptPct + rest
                            : "Over the last " + sh.windowMonths() + (sh.windowMonths() == 1 ? " month" : " months")
                                    + " you kept " + keptPct + rest,
                    Map.of("actualPct", sh.actualSavingsRatePct(), "targetPct", sh.targetSavingsRatePct())));
        }
        // Most urgent first (Phase 13.2: Home shows the first three). List.sort is stable, so
        // each level keeps the order it was found in.
        out.sort(java.util.Comparator.comparingInt(i -> severityRank(i.severity())));
        return out;
    }

    /** Already over says by how much; heading over says where it's heading. */
    private static String breachTitle(BudgetVsActualItem it, boolean over, boolean running) {
        String limit = " its " + Rupees.of(it.budget()) + (Categories.FIXED.contains(it.category()) ? " commitment" : " budget");
        String by = over ? " by " + Rupees.of(it.delta().negate()) : "";
        if (!running) {
            return it.category() + " went over" + limit + by + " (" + Rupees.of(it.actual()) + " in all)";
        }
        // Rounded up: a pace just over the budget must still read as over it.
        String pace = it.projectedActual().compareTo(it.actual()) > 0
                ? ", on pace for " + Rupees.of(it.projectedActual().setScale(0, RoundingMode.CEILING)) : "";
        return it.category() + (over ? " is over" : " is heading over") + limit + by
                + " (" + Rupees.of(it.actual()) + " so far" + pace + ")";
    }

    /** {@code over} is there only once it's over. */
    private static Map<String, Object> breachFigures(BudgetVsActualItem it, boolean over) {
        Map<String, Object> figures = new java.util.LinkedHashMap<>(Map.of("category", it.category(), "budget", it.budget(),
                "actual", it.actual(), "projected", it.projectedActual()));
        if (over) {
            figures.put("over", it.delta().negate());
        }
        return figures;
    }

    private static int severityRank(String severity) {
        return switch (severity) {
            case "alert" -> 0;
            case "warn" -> 1;
            case "info" -> 2;
            default -> 3;
        };
    }

    private java.util.Optional<Insight> detectSubscriptionCreep() {
        List<YearMonth> ms = trailingCompleteMonths(4);
        if (ms.size() < 3) {
            return java.util.Optional.empty();
        }
        // merchant -> (ym -> total)
        Map<String, Map<String, BigDecimal>> byMerchant = new java.util.HashMap<>();
        for (CategoryMonthTotal r : txns.merchantMonthlyTotals(fmt(ms.get(0)), fmt(ms.get(ms.size() - 1)))) {
            byMerchant.computeIfAbsent(r.getCategory(), k -> new java.util.HashMap<>()).put(r.getYm(), r.getTotal());
        }
        // recurring = present in >=3 of the window's months.
        List<String> recurring = byMerchant.entrySet().stream()
                .filter(e -> e.getValue().size() >= 3).map(Map.Entry::getKey).toList();
        if (recurring.isEmpty()) {
            return java.util.Optional.empty();
        }
        String latest = ms.get(ms.size() - 1).toString();
        BigDecimal latestTotal = BigDecimal.ZERO;
        BigDecimal priorSum = BigDecimal.ZERO;
        int priorCount = ms.size() - 1;
        for (String m : recurring) {
            Map<String, BigDecimal> perMonth = byMerchant.get(m);
            latestTotal = latestTotal.add(perMonth.getOrDefault(latest, BigDecimal.ZERO));
            for (int i = 0; i < ms.size() - 1; i++) {
                priorSum = priorSum.add(perMonth.getOrDefault(ms.get(i).toString(), BigDecimal.ZERO));
            }
        }
        BigDecimal priorAvg = priorCount == 0 ? BigDecimal.ZERO
                : priorSum.divide(BigDecimal.valueOf(priorCount), 2, RoundingMode.HALF_UP);
        if (priorAvg.signum() > 0 && latestTotal.compareTo(priorAvg.multiply(BigDecimal.valueOf(1.15))) > 0) {
            return java.util.Optional.of(new Insight("SUBSCRIPTION_CREEP", "warn",
                    "Recurring merchant spend rose to " + Rupees.of(latestTotal) + " (was ~"
                            + Rupees.of(priorAvg) + "/mo across " + recurring.size() + " recurring merchants)",
                    Map.of("latest", scale2(latestTotal), "priorAvg", priorAvg, "merchants", recurring.size())));
        }
        return java.util.Optional.empty();
    }

    // ----------------------------------------------------------------- shared helpers

    private UserProfile profile() {
        return profiles.findById(UserProfileRepository.SINGLETON_ID)
                .orElseThrow(() -> new IllegalStateException("user_profile singleton row missing (V5 seed)"));
    }

    /** This month's salary (Phase 12) if set; else the trailing income-row average; else null (incomplete). */
    private BigDecimal resolvedMonthlyIncome() {
        BigDecimal pay = salary.salaryFor(YearMonth.now(clock));
        if (pay != null) {
            return pay;
        }
        List<YearMonth> ms = trailingCompleteMonths(props.getSavingsWindowMonths());
        if (ms.isEmpty()) {
            return null;
        }
        var rows = txns.incomeByMonth(fmt(ms.get(0)), fmt(ms.get(ms.size() - 1)));
        if (rows.isEmpty()) {
            return null;
        }
        BigDecimal sum = rows.stream().map(r -> r.getTotal()).reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(rows.size()), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal essentialAvgMonthly() {
        List<YearMonth> ms = trailingCompleteMonths(props.getEssentialWindowMonths());
        if (ms.isEmpty()) {
            return scale2(BigDecimal.ZERO);
        }
        BigDecimal sum = txns.expenseByNatureInRange(fmt(ms.get(0)), fmt(ms.get(ms.size() - 1))).stream()
                .filter(r -> nature.isEssential(r.getCategory(), r.getSubcategory()))
                .map(CategorySubMonthTotal::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(ms.size()), 2, RoundingMode.HALF_UP);
    }

    private BigDecimal avgMonthlyExpense() {
        List<YearMonth> ms = trailingCompleteMonths(props.getSavingsWindowMonths());
        if (ms.isEmpty()) {
            return scale2(BigDecimal.ZERO);
        }
        BigDecimal sum = txns.expenseByNatureInRange(fmt(ms.get(0)), fmt(ms.get(ms.size() - 1))).stream()
                .map(CategorySubMonthTotal::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
        return sum.divide(BigDecimal.valueOf(ms.size()), 2, RoundingMode.HALF_UP);
    }

    /** category -> 12-month monthly average (from the tested category-averages view). */
    private Map<String, BigDecimal> avg12ByCategory() {
        CategoryAverages avgs = summary.categoryAverages();
        Map<String, BigDecimal> m = avgs.categories().stream()
                .collect(Collectors.toMap(CategoryAverages.Item::category, CategoryAverages.Item::avg12));
        if (avgs.investment() != null) {
            m.put(avgs.investment().category(), avgs.investment().avg12());
        }
        return m;
    }

    /** Complete months (before the current calendar month) with data, latest {@code n}. */
    private List<YearMonth> trailingCompleteMonths(int n) {
        YearMonth current = YearMonth.now(clock);
        List<YearMonth> complete = summary.months().stream()
                .map(YearMonth::parse).filter(m -> m.isBefore(current)).sorted().toList();
        return complete.size() <= n ? complete : complete.subList(complete.size() - n, complete.size());
    }

    private static String ageBracket(Integer age) {
        if (age == null) {
            return null;
        }
        if (age < 30) {
            return "in your 20s or younger";
        }
        if (age < 40) {
            return "in your 30s";
        }
        if (age < 50) {
            return "in your 40s";
        }
        return "50 or older";
    }

    /** Ascending rule-of-thumb savings-rate guideline by age (stated as a guideline, never authority). */
    private static BigDecimal benchmarkRatePct(int age) {
        if (age < 30) {
            return BigDecimal.valueOf(15);
        }
        if (age < 40) {
            return BigDecimal.valueOf(20);
        }
        if (age < 50) {
            return BigDecimal.valueOf(25);
        }
        return BigDecimal.valueOf(30);
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private static String fmt(YearMonth m) {
        return "%04d-%02d".formatted(m.getYear(), m.getMonthValue());
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }

    private static BigDecimal scale2(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
