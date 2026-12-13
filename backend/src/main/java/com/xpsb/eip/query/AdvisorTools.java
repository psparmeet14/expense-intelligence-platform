package com.xpsb.eip.query;

import com.xpsb.eip.advisor.AdvisorService;
import com.xpsb.eip.advisor.AffordabilityVerdict;
import com.xpsb.eip.advisor.BudgetHealth;
import com.xpsb.eip.advisor.Insight;
import com.xpsb.eip.advisor.SavingsHealth;
import com.xpsb.eip.advisor.SpendingRecap;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Phase 7 — the advisor tool set (five tools), the judgment counterpart to {@link QueryTools}.
 * Each maps 1:1 to a method on {@link AdvisorService}, which computes the verdict in Java. The
 * model may narrate what these return but must not change it — the verdict/figures the tool
 * emits are the answer. One instance per query; records its validated calls for the trace.
 */
public class AdvisorTools {

    private final AdvisorService advisor;
    private final List<ToolInvocation> invocations = new ArrayList<>();

    public AdvisorTools(AdvisorService advisor) {
        this.advisor = advisor;
    }

    @Tool(name = "check_affordability",
            description = "Decide whether the user can afford a purchase. THE VERDICT IS COMPUTED FOR YOU — "
                    + "state it as-is: COMFORTABLE, STRETCH (affordable but tight), POSTPONE (more than what's left to "
                    + "spend this month after their commitments and set-asides — do NOT soften this into a yes), or "
                    + "PROFILE_INCOMPLETE (salary or monthly commitments not set yet). Use for any 'should I buy / can I "
                    + "afford X for ₹N' question. 'category' is optional; give one of the 11 when the user names what "
                    + "they're buying. 'setAside' is optional: the name of a set-aside the user says they'll pay from.")
    public AffordabilityVerdict checkAffordability(
            @ToolParam(description = "the purchase amount in rupees, e.g. 60000") double amount,
            @ToolParam(description = "optional: one of the 11 categories the purchase falls under", required = false) String category,
            @ToolParam(description = "optional: the name of the set-aside to pay from, e.g. Phone", required = false) String setAside) {
        String cat = blankToNull(category);
        String setAsideName = blankToNull(setAside);
        invocations.add(new ToolInvocation("check_affordability",
                params("amount", amount, "category", cat, "setAside", setAsideName)));
        Long setAsideId = setAsideName == null ? null : advisor.setAsideIdNamed(setAsideName);
        return advisor.affordability(BigDecimal.valueOf(amount), cat, setAsideId);
    }

    @Tool(name = "savings_health",
            description = "The user's savings rate vs their target and an age rule of thumb, plus emergency-fund "
                    + "months if known. Use for 'am I saving enough', 'should I save more', savings-rate questions. "
                    + "Investments count as savings. Always relay it as a guideline, not professional advice.")
    public SavingsHealth savingsHealth() {
        invocations.add(new ToolInvocation("savings_health", Map.of()));
        return advisor.savingsHealth();
    }

    @Tool(name = "budget_health",
            description = "Per-category budget status for a month with drift vs the user's typical spend and, for "
                    + "over-budget categories, the top contributing subcategories. Use for 'where should I cut', "
                    + "'which categories are over budget'. 'month' optional (defaults to the current month).")
    public BudgetHealth budgetHealth(
            @ToolParam(description = "optional month YYYY-MM; defaults to the current month", required = false) String month) {
        YearMonth ym = parseMonthOrNull(month);
        invocations.add(new ToolInvocation("budget_health", params("month", ym == null ? null : ym.toString())));
        return advisor.budgetHealth(ym);
    }

    @Tool(name = "spending_recap",
            description = "Essential vs discretionary spending over the last N complete months, with the per-category "
                    + "split. Use for 'what did I spend on', 'what was necessary vs not', shopping recaps. 'months' "
                    + "optional (default 6); 'nature' optional filter: essential | discretionary.")
    public SpendingRecap spendingRecap(
            @ToolParam(description = "optional number of trailing complete months (default 6)", required = false) Integer months,
            @ToolParam(description = "optional filter: essential | discretionary", required = false) String nature) {
        int n = months == null ? 6 : months;
        invocations.add(new ToolInvocation("spending_recap", params("months", n, "nature", blankToNull(nature))));
        return advisor.spendingRecap(n, blankToNull(nature));
    }

    @Tool(name = "monthly_insights",
            description = "The rule-generated review of a month: budget breaches, spending drift vs typical, "
                    + "subscription creep, and any savings-rate gap — each already backed by figures. Use for "
                    + "'what can I improve', 'how am I doing this month'. 'month' optional (defaults to current).")
    public List<Insight> monthlyInsights(
            @ToolParam(description = "optional month YYYY-MM; defaults to the current month", required = false) String month) {
        YearMonth ym = parseMonthOrNull(month);
        invocations.add(new ToolInvocation("monthly_insights", params("month", ym == null ? null : ym.toString())));
        return advisor.monthlyInsights(ym);
    }

    /** The validated advisor-tool trace for this query, in call order. */
    public List<ToolInvocation> invocations() {
        return List.copyOf(invocations);
    }

    private static YearMonth parseMonthOrNull(String month) {
        String m = blankToNull(month);
        if (m == null) {
            return null;
        }
        try {
            return YearMonth.parse(m);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("month must be in YYYY-MM form (e.g. 2026-05); got '" + month + "'");
        }
    }

    private static String blankToNull(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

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
