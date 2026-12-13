package com.xpsb.eip.web;

import com.xpsb.eip.budget.BudgetService;
import com.xpsb.eip.web.dto.BudgetSettingsResponse;
import com.xpsb.eip.web.dto.BudgetUpdateRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Budget settings (Phase 10). GET is demo-readable; PUT is owner-only (see SecurityConfig) and
 * changes budgets from the current month onward — past months keep theirs (BudgetService).
 */
@RestController
@RequestMapping("/api/budgets")
public class BudgetController {

    private final BudgetService budgets;

    public BudgetController(BudgetService budgets) {
        this.budgets = budgets;
    }

    @GetMapping
    public BudgetSettingsResponse get() {
        return BudgetSettingsResponse.of(budgets.current());
    }

    @PutMapping
    public BudgetSettingsResponse update(@RequestBody BudgetUpdateRequest request) {
        List<BudgetService.Change> changes = request.budgets() == null ? null : request.budgets().stream()
                .map(i -> new BudgetService.Change(i.category(), i.budget()))
                .toList();
        return BudgetSettingsResponse.of(budgets.update(changes, Boolean.TRUE.equals(request.commitments())));
    }
}
