package com.xpsb.eip.web;

import com.xpsb.eip.plan.FlexibleMoneyService;
import com.xpsb.eip.web.dto.PlanResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Plan's summary (Phase 13.3). Read-only, so the demo can use it. */
@RestController
@RequestMapping("/api/plan")
public class PlanController {

    private final FlexibleMoneyService flexibleMoney;

    public PlanController(FlexibleMoneyService flexibleMoney) {
        this.flexibleMoney = flexibleMoney;
    }

    @GetMapping
    public PlanResponse get() {
        return PlanResponse.of(flexibleMoney.plan());
    }
}
