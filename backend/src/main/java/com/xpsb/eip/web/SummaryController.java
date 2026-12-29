package com.xpsb.eip.web;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.model.Attention;
import com.xpsb.eip.service.model.BudgetVsActualItem;
import com.xpsb.eip.service.model.CategoryAverages;
import com.xpsb.eip.service.model.CategoryTotals;
import com.xpsb.eip.service.model.Commitments;
import com.xpsb.eip.web.dto.BudgetVsActualResponse;
import com.xpsb.eip.web.dto.ByCategoryResponse;
import com.xpsb.eip.web.dto.BySubcategoryResponse;
import com.xpsb.eip.web.dto.TrendResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;

/** Adapter-in: parses params, maps service output to DTOs. No logic. */
@RestController
@RequestMapping("/api")
public class SummaryController {

    private static final String CURRENCY = "INR";

    private final SummaryService summaryService;

    public SummaryController(SummaryService summaryService) {
        this.summaryService = summaryService;
    }

    @GetMapping("/months")
    public List<String> months() {
        return summaryService.months();
    }

    @GetMapping("/summary/budget-vs-actual")
    public BudgetVsActualResponse budgetVsActual(@RequestParam(value = "month", required = false) YearMonth requested) {
        YearMonth month = requested == null ? summaryService.currentMonth() : requested;   // none: the server's month
        var meta = summaryService.projectionMeta(month);
        var lines = summaryService.budgetVsActual(month);
        var items = lines.stream()
                .map(i -> new BudgetVsActualResponse.Item(
                        i.category(), i.budget(), i.actual(), i.delta(),
                        i.pctUsed(), i.goalType(), i.status(),
                        i.projectedActual(), i.projectedPctUsed(), i.projectedStatus(),
                        Categories.FIXED.contains(i.category()), i.fromSetAsides(),
                        attentionOf(i, meta.partialMonth())))
                .toList();
        return new BudgetVsActualResponse(month.toString(), CURRENCY,
                meta.partialMonth(), meta.daysElapsed(), meta.daysInMonth(),
                meta.lastEntry() == null ? null : meta.lastEntry().toString(), meta.behindDays(), meta.behind(),
                Commitments.of(lines), items);
    }

    /** Null when there's nothing to say. */
    private static Attention attentionOf(BudgetVsActualItem item, boolean monthRunning) {
        Attention attention = Attention.of(item, monthRunning);
        return attention == Attention.NONE ? null : attention;
    }

    @GetMapping("/summary/by-category")
    public ByCategoryResponse byCategory(@RequestParam("month") YearMonth month) {
        var summary = summaryService.byCategory(month);
        var items = summary.items().stream()
                .map(i -> new ByCategoryResponse.Item(
                        i.category(), i.total(), i.txnCount(), i.pctOfTotal()))
                .toList();
        return new ByCategoryResponse(month.toString(), CURRENCY, summary.totalSpent(), items);
    }

    @GetMapping("/summary/by-subcategory")
    public BySubcategoryResponse bySubcategory(@RequestParam("month") YearMonth month,
                                               @RequestParam("category") String category,
                                               @RequestParam(value = "txnType", required = false) String txnType) {
        var summary = summaryService.bySubcategory(month, category, txnType);
        var items = summary.items().stream()
                .map(i -> new BySubcategoryResponse.Item(
                        i.subcategory(), i.total(), i.txnCount(), i.pctOfCategory()))
                .toList();
        return new BySubcategoryResponse(month.toString(), category, txnType, CURRENCY,
                summary.total(), items);
    }

    @GetMapping("/summary/trend")
    public TrendResponse trend(@RequestParam("from") YearMonth from,
                               @RequestParam("to") YearMonth to) {
        var points = summaryService.trend(from, to).stream()
                .map(p -> new TrendResponse.Point(p.month(), p.totalSpent(), p.totalInvested()))
                .toList();
        return new TrendResponse(from.toString(), to.toString(), CURRENCY, points);
    }

    /**
     * Category averages (Phase 3.2). The {@link CategoryAverages} record is purpose-built for
     * this endpoint and already the exact wire shape (like {@code /months} returning its list
     * directly), so it's returned as-is rather than copied field-for-field into a DTO.
     */
    @GetMapping("/summary/category-averages")
    public CategoryAverages categoryAverages() {
        return summaryService.categoryAverages();
    }

    /**
     * Cross-category total (Phase 4.1 sum_categories). Scope is exactly one of {@code month}
     * or {@code from}+{@code to} — supplying both, or a half-range, is a 400. Category rules
     * (unknown / Investment → 422) live in the service.
     */
    @GetMapping("/summary/total")
    public CategoryTotals total(@RequestParam("categories") List<String> categories,
                                @RequestParam(value = "month", required = false) YearMonth month,
                                @RequestParam(value = "from", required = false) YearMonth from,
                                @RequestParam(value = "to", required = false) YearMonth to) {
        boolean hasMonth = month != null;
        boolean hasRange = from != null && to != null;
        if (hasMonth && (from != null || to != null)) {
            throw new BadRequestException("provide either 'month' or 'from'+'to', not both");
        }
        if (!hasMonth && !hasRange) {
            throw new BadRequestException("provide 'month', or both 'from' and 'to'");
        }
        if (hasMonth) {
            return summaryService.categoryTotals(categories, month, month, true);
        }
        if (from.isAfter(to)) {
            throw new BadRequestException("'from' must not be after 'to'");
        }
        return summaryService.categoryTotals(categories, from, to, false);
    }
}
