package com.xpsb.eip.web;

import com.xpsb.eip.entry.CreateTransactionCommand;
import com.xpsb.eip.entry.CreatedTransaction;
import com.xpsb.eip.entry.TransactionCreateService;
import com.xpsb.eip.service.TransactionQueryService;
import com.xpsb.eip.service.model.CategoryTransactions;
import com.xpsb.eip.setaside.SetAsideService;
import com.xpsb.eip.web.dto.CreateTransactionRequest;
import com.xpsb.eip.web.dto.SetAsideAssignRequest;
import com.xpsb.eip.web.dto.TransactionsResponse;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.UUID;

/**
 * Adapter-in for row-level reads (drill-down) and the Phase 3 create path. Thin: parses
 * params / maps the DTO; all validation + provenance live in the services.
 *
 * <p>⚠ Pre-deploy gate: {@code POST /api/transactions} (create) and
 * {@code PATCH /…/categorization} (review) are mutable and have NO authentication —
 * localhost-only. Add authn/authz before exposing the app anywhere.
 */
@RestController
@RequestMapping("/api")
public class TransactionController {

    private static final String CURRENCY = "INR";

    private final TransactionQueryService transactionQueryService;
    private final TransactionCreateService transactionCreateService;
    private final SetAsideService setAsides;

    public TransactionController(TransactionQueryService transactionQueryService,
                                 TransactionCreateService transactionCreateService, SetAsideService setAsides) {
        this.setAsides = setAsides;
        this.transactionQueryService = transactionQueryService;
        this.transactionCreateService = transactionCreateService;
    }

    @GetMapping("/transactions")
    public TransactionsResponse transactions(@RequestParam("month") YearMonth month,
                                             @RequestParam("category") String category,
                                             @RequestParam(value = "txnType", required = false) String txnType,
                                             @RequestParam(value = "status", required = false) String status) {
        CategoryTransactions result = transactionQueryService.transactionsFor(month, category, txnType, status);
        var items = result.items().stream()
                .map(i -> new TransactionsResponse.TransactionView(
                        i.date(), i.amount(), i.txnType(),
                        i.subcategory(), i.merchant(), i.description(),
                        i.categorizationStatus(),
                        i.lineItems().stream()
                                .map(li -> new TransactionsResponse.ItemView(
                                        li.label(), li.amount(), li.subcategory()))
                                .toList()))
                .toList();
        return new TransactionsResponse(month.toString(), category, CURRENCY,
                result.total(), result.count(), items);
    }

    /** Create a transaction from the entry form. 201 on success; 422 on any invalid field. */
    @PostMapping("/transactions")
    @ResponseStatus(HttpStatus.CREATED)
    public CreatedTransaction create(@RequestBody CreateTransactionRequest request) {
        var items = request.items() == null ? null
                : request.items().stream()
                        .map(i -> new com.xpsb.eip.split.ExtractedItem(i.label(), i.amount(), i.subcategory()))
                        .toList();
        return transactionCreateService.create(new CreateTransactionCommand(
                request.date(), request.amount(), request.txnType(), request.category(),
                request.subcategory(), request.merchant(), request.description(),
                request.suggestionSource(), items, request.setAsideId()));
    }

    /**
     * Pay an entry from a set-aside, or from the month again ({@code setAsideId} null) — Phase
     * 13.3. Owner-only (SecurityConfig); PATCH is already in CorsConfig.
     */
    @PatchMapping("/transactions/{id}/set-aside")
    public SetAsideService.Assignment assignSetAside(@PathVariable("id") UUID id,
                                                     @RequestBody SetAsideAssignRequest request) {
        return setAsides.assign(id, request.setAsideId());
    }
}
