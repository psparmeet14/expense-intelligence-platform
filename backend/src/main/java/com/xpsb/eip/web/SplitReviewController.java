package com.xpsb.eip.web;

import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.split.ExtractedItem;
import com.xpsb.eip.split.SplitReviewCommand;
import com.xpsb.eip.split.SplitService;
import com.xpsb.eip.web.dto.SplitQueueResponse;
import com.xpsb.eip.web.dto.SplitReviewRequest;
import com.xpsb.eip.web.dto.SplitReviewResponse;
import com.xpsb.eip.web.dto.SplitSuggestRequest;
import com.xpsb.eip.web.dto.SplitSuggestResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Adapter-in for the split-review flow (Phase 5). Thin: maps DTOs to the service command;
 * every invariant (zero balance, taxonomy, PENDING_REVIEW-only, optimistic lock, parent
 * immutability) lives in {@link SplitService}, never here.
 *
 * <p>⚠ Pre-deploy gate: PATCH mutates data and has NO authentication — localhost-only.
 * Add authn/authz before exposing the app anywhere (see db/README).
 */
@RestController
@RequestMapping("/api")
public class SplitReviewController {

    private final SplitService splitService;

    public SplitReviewController(SplitService splitService) {
        this.splitService = splitService;
    }

    /**
     * Entry-time split suggestion (Phase 5 fast-follow). Read-only: proposes the items the
     * description states, subcategories sanitized. Empty list when the row isn't multi-item or
     * no extractor is wired (keyless boot) — the form then simply shows no proposal.
     */
    @PostMapping("/split/suggest")
    public SplitSuggestResponse suggest(@RequestBody SplitSuggestRequest request) {
        List<SplitSuggestResponse.Item> items = splitService.suggest(request.description(), request.category()).stream()
                .map(e -> new SplitSuggestResponse.Item(e.label(), e.amount(), e.subcategory()))
                .toList();
        return new SplitSuggestResponse(items);
    }

    @GetMapping("/splits/queue")
    public SplitQueueResponse queue() {
        List<SplitQueueResponse.Entry> entries = splitService.queue().stream()
                .map(e -> new SplitQueueResponse.Entry(
                        e.row().getTxnId(), e.row().getVersion(), e.row().getTxnDate(),
                        e.row().getAmount(), e.row().getCategory(), e.row().getDescription(),
                        e.proposedItems().stream()
                                .map(i -> new SplitQueueResponse.ProposedItem(
                                        i.label(), i.amount(), i.subcategory()))
                                .toList()))
                .toList();
        return new SplitQueueResponse(entries.size(), entries);
    }

    @PatchMapping("/transactions/{id}/split")
    public SplitReviewResponse review(@PathVariable("id") UUID id, @RequestBody SplitReviewRequest request) {
        List<ExtractedItem> items = request.items() == null ? null
                : request.items().stream()
                        .map(i -> new ExtractedItem(i.label(), i.amount(), i.subcategory()))
                        .toList();
        Transaction updated = splitService.review(id,
                new SplitReviewCommand(request.action(), request.version(), items));
        return new SplitReviewResponse(updated.getTxnId().toString(), updated.getVersion(),
                updated.getSplitStatus());
    }
}
