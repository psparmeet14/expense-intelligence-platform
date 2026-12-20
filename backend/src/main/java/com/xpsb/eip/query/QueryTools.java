package com.xpsb.eip.query;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TransactionQueryService;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.service.model.CategoryAverages;
import com.xpsb.eip.service.model.CategorySummary;
import com.xpsb.eip.service.model.CategoryTotals;
import com.xpsb.eip.service.model.CategoryTransactions;
import com.xpsb.eip.service.model.TrendPoint;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Phase 4 (+4.1) — the closed, read-only tool set the NL-query LLM may call (seven tools). Each
 * maps 1:1 to a tested read method on {@link SummaryService}/{@link TransactionQueryService} and
 * runs in-process (no HTTP loop back into the app). Every number the model can quote therefore
 * originates in SummaryService's verified math — including cross-category sums and averages, so
 * the model never adds numbers itself; it never sees SQL and cannot express a write or an
 * unbounded scan — the capability set is the guarantee.
 *
 * <p>One instance per query. It records each <em>validated</em> invocation (tool + params) so
 * the caller can render a "how I got this" trace. Parameter validation — month within the
 * data's real range, category one of the 11 — throws {@link IllegalArgumentException}; Spring AI
 * feeds that message back to the model so it can recover (e.g. ask which year "May" meant).
 */
public class QueryTools {

    private final SummaryService summary;
    private final TransactionQueryService txns;
    private final List<String> availableMonths;         // snapshot for this query; also the valid range
    private final List<ToolInvocation> invocations = new ArrayList<>();

    public QueryTools(SummaryService summary, TransactionQueryService txns) {
        this.summary = summary;
        this.txns = txns;
        this.availableMonths = summary.months();
    }

    @Tool(name = "list_months",
            description = "List the year-months (YYYY-MM) that have recorded data, ascending. Call this "
                    + "first whenever the user's month is ambiguous (e.g. 'May' without a year) or unstated.")
    public List<String> listMonths() {
        invocations.add(new ToolInvocation("list_months", Map.of()));
        return availableMonths;
    }

    @Tool(name = "budget_vs_actual",
            description = "Budget vs actual for one month. Per budgeted category: the budget, actual-to-date, "
                    + "delta (money left for caps / surplus for the Investment target), %used, status, and the "
                    + "month-end projection. Spending paid from a set-aside is left out of actual (planned for, not "
                    + "overspending); fromSetAsides says how much. All amounts are already computed — quote them "
                    + "verbatim, never add them.")
    public List<BudgetVsActualItem> budgetVsActual(
            @ToolParam(description = "month as YYYY-MM, e.g. 2026-05") String month) {
        YearMonth ym = requireMonth(month);
        invocations.add(new ToolInvocation("budget_vs_actual", Map.of("month", ym.toString())));
        return summary.budgetVsActual(ym);
    }

    @Tool(name = "category_breakdown",
            description = "Category spending breakdown for one month (expense flow only; Investment excluded): "
                    + "each category's total, transaction count, and share of the month's spend. This is the tool "
                    + "for 'how much did I spend on <category> in <month>'.")
    public CategorySummary categoryBreakdown(
            @ToolParam(description = "month as YYYY-MM, e.g. 2026-05") String month) {
        YearMonth ym = requireMonth(month);
        invocations.add(new ToolInvocation("category_breakdown", Map.of("month", ym.toString())));
        return summary.byCategory(ym);
    }

    @Tool(name = "spending_trend",
            description = "Spending trend across an inclusive month range: per month the total spent "
                    + "(consumption) and total invested. Use for 'trend', 'over time', or month-to-month comparisons.")
    public List<TrendPoint> spendingTrend(
            @ToolParam(description = "start month YYYY-MM, inclusive") String from,
            @ToolParam(description = "end month YYYY-MM, inclusive") String to) {
        YearMonth fromYm = requireMonth(from);
        YearMonth toYm = requireMonth(to);
        invocations.add(new ToolInvocation("spending_trend", Map.of("from", fromYm.toString(), "to", toYm.toString())));
        return summary.trend(fromYm, toYm);
    }

    @Tool(name = "list_transactions",
            description = "The individual transactions in ONE category for one month (chronological), plus the "
                    + "category total and count. 'category' is required and must be one of the 11. Optional 'txnType' "
                    + "(expense|income|investment|transfer) and 'status' filters. Use to answer 'what was my biggest "
                    + "X' or 'list my Y'.")
    public CategoryTransactions listTransactions(
            @ToolParam(description = "month as YYYY-MM") String month,
            @ToolParam(description = "exactly one of the 11 categories (required)") String category,
            @ToolParam(description = "optional flow filter: expense|income|investment|transfer", required = false) String txnType,
            @ToolParam(description = "optional categorization_status filter", required = false) String status) {
        YearMonth ym = requireMonth(month);
        String cat = requireCategory(category);
        invocations.add(new ToolInvocation("list_transactions",
                params("month", ym.toString(), "category", cat, "txnType", blankToNull(txnType), "status", blankToNull(status))));
        return txns.transactionsFor(ym, cat, blankToNull(txnType), blankToNull(status));
    }

    @Tool(name = "sum_categories",
            description = "Total spend across one or more categories over a scope. ALWAYS use this (never "
                    + "category_breakdown per category) when the user names two or more categories together or "
                    + "asks for a 'combined' / 'total' / 'together' figure — it returns the grand total you need. "
                    + "Give 'categories' (each one of the 11, but NOT Investment — it is tracked separately) and "
                    + "either 'month' OR both 'from'+'to' (YYYY-MM). Returns each category's total plus the grand "
                    + "total — quote those verbatim; NEVER add categories together yourself.")
    public CategoryTotals sumCategories(
            @ToolParam(description = "categories to total; each one of the 11, not Investment") List<String> categories,
            @ToolParam(description = "single month YYYY-MM (use this OR from+to)", required = false) String month,
            @ToolParam(description = "range start YYYY-MM, with 'to'", required = false) String from,
            @ToolParam(description = "range end YYYY-MM, with 'from'", required = false) String to) {
        boolean hasMonth = blankToNull(month) != null;
        boolean hasRange = blankToNull(from) != null && blankToNull(to) != null;
        if (hasMonth == hasRange) {
            throw new IllegalArgumentException("provide either 'month' or both 'from' and 'to' (not both, not neither)");
        }
        YearMonth fromYm = requireMonth(hasMonth ? month : from);
        YearMonth toYm = hasMonth ? fromYm : requireMonth(to);
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("categories", categories);
        if (hasMonth) {
            p.put("month", fromYm.toString());
        } else {
            p.put("from", fromYm.toString());
            p.put("to", toYm.toString());
        }
        invocations.add(new ToolInvocation("sum_categories", p));
        return summary.categoryTotals(categories, fromYm, toYm, hasMonth);   // service rejects Investment/unknown
    }

    @Tool(name = "category_averages",
            description = "Monthly average AND median spend per category over trailing-12 and all-time windows of "
                    + "COMPLETE months (the in-progress month is excluded). Use for 'average / typical / normal / "
                    + "how much do I usually spend' questions. Prefer avg12 as the headline; the result also names "
                    + "the window and the excluded month.")
    public CategoryAverages categoryAverages() {
        invocations.add(new ToolInvocation("category_averages", Map.of()));
        return summary.categoryAverages();
    }

    /** The validated tool trace for this query, in call order. */
    public List<ToolInvocation> invocations() {
        return List.copyOf(invocations);
    }

    // --- parameter validation (structured errors the model can recover from) ---

    YearMonth requireMonth(String month) {
        YearMonth ym;
        try {
            ym = YearMonth.parse(month == null ? "" : month.trim());
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException(
                    "month must be in YYYY-MM form (e.g. 2026-05); got '" + month + "'");
        }
        if (!availableMonths.isEmpty()) {
            String min = availableMonths.stream().min(Comparator.naturalOrder()).orElseThrow();
            String max = availableMonths.stream().max(Comparator.naturalOrder()).orElseThrow();
            String ymStr = ym.toString();
            if (ymStr.compareTo(min) < 0 || ymStr.compareTo(max) > 0) {
                throw new IllegalArgumentException(
                        "no data for " + ymStr + "; recorded months run " + min + " to " + max);
            }
        }
        return ym;
    }

    String requireCategory(String category) {
        if (!Categories.isValid(category)) {
            throw new IllegalArgumentException(
                    "category must be exactly one of: " + String.join(", ", Categories.ALL));
        }
        return category;
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    /** Like Map.of but drops null values (optional params), preserving insertion order. */
    private static Map<String, Object> params(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (kv[i + 1] != null) {
                m.put((String) kv[i], kv[i + 1]);
            }
        }
        return m;
    }
}
