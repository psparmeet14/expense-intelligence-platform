package com.xpsb.eip.web;

import com.xpsb.eip.entry.CreateTransactionCommand;
import com.xpsb.eip.entry.CreatedTransaction;
import com.xpsb.eip.entry.EntryChangeService;
import com.xpsb.eip.entry.TransactionCreateService;
import com.xpsb.eip.service.TransactionQueryService;
import com.xpsb.eip.service.model.CategoryTransactions;
import com.xpsb.eip.setaside.SetAsideService;
import com.xpsb.eip.split.ExtractedItem;
import com.xpsb.eip.web.dto.ChangeTransactionRequest;
import com.xpsb.eip.web.dto.CreateTransactionRequest;
import com.xpsb.eip.web.dto.SetAsideAssignRequest;
import com.xpsb.eip.web.dto.SubcategoryRequest;
import com.xpsb.eip.web.dto.TransactionsResponse;
import com.xpsb.eip.web.dto.VersionRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

/**
 * Adapter-in for row-level reads (drill-down) and the Phase 3 create path. Thin: parses
 * params / maps the DTO; all validation + provenance live in the services.
 *
 * <p>Every write here is owner-only, listed by path in {@code SecurityConfig} — a new one must be
 * added there, or the demo account can use it.
 */
@RestController
@RequestMapping("/api")
public class TransactionController {

    private static final String CURRENCY = "INR";

    private final TransactionQueryService transactionQueryService;
    private final TransactionCreateService transactionCreateService;
    private final EntryChangeService changes;
    private final SetAsideService setAsides;

    public TransactionController(TransactionQueryService transactionQueryService,
                                 TransactionCreateService transactionCreateService, EntryChangeService changes,
                                 SetAsideService setAsides) {
        this.changes = changes;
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
        return transactionCreateService.create(new CreateTransactionCommand(
                request.date(), request.amount(), request.txnType(), request.category(),
                request.subcategory(), request.merchant(), request.description(),
                request.suggestionSource(), items(request.items()), request.setAsideId(), request.id()));
    }

    /** One whole entry, for the form that changes it (Phase 13.4). */
    @GetMapping("/transactions/{id}")
    public EntryChangeService.Entry entry(@PathVariable("id") UUID id) {
        return changes.get(id);
    }

    /** Change an entry made in the app. 422 for an imported one, 409 when it changed meanwhile. */
    @PutMapping("/transactions/{id}")
    public EntryChangeService.Entry change(@PathVariable("id") UUID id, @RequestBody ChangeTransactionRequest request) {
        return changes.change(id, request.version(), new CreateTransactionCommand(
                request.date(), request.amount(), request.txnType(), request.category(),
                request.subcategory(), request.merchant(), request.description(),
                request.suggestionSource(), items(request.items()), request.setAsideId()));
    }

    /** Delete an entry made in the app, for good. POST, so CORS needs no DELETE. */
    @PostMapping("/transactions/{id}/delete")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable("id") UUID id, @RequestBody VersionRequest request) {
        changes.delete(id, request.version());
    }

    /** Choose the subcategory of any entry, or of one item of its split. */
    @PatchMapping("/transactions/{id}/subcategory")
    public EntryChangeService.Entry subcategory(@PathVariable("id") UUID id, @RequestBody SubcategoryRequest request) {
        return changes.chooseSubcategory(id, request.version(), request.itemId(), request.subcategory());
    }

    private static List<ExtractedItem> items(List<CreateTransactionRequest.Item> items) {
        return items == null ? null : items.stream()
                .map(i -> new ExtractedItem(i.label(), i.amount(), i.subcategory()))
                .toList();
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
