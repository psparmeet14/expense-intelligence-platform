package com.xpsb.eip.web;

import com.xpsb.eip.ledger.LedgerService;
import com.xpsb.eip.web.dto.LedgerResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;

/**
 * The transactions ledger (Phase 11): every line newest first, split entries item by item.
 * Read-only, so demo-readable like the rest of {@code /api/**}.
 */
@RestController
@RequestMapping("/api/ledger")
public class LedgerController {

    private final LedgerService ledger;

    public LedgerController(LedgerService ledger) {
        this.ledger = ledger;
    }

    @GetMapping
    public LedgerResponse page(@RequestParam(value = "page", required = false) Integer page,
                               @RequestParam(value = "size", required = false) Integer size,
                               @RequestParam(value = "month", required = false) YearMonth month,
                               @RequestParam(value = "category", required = false) String category,
                               @RequestParam(value = "q", required = false) String q) {
        return LedgerResponse.of(ledger.page(new LedgerService.Query(page, size, month, category, q)));
    }
}
