package com.xpsb.eip.web;

import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.review.ReviewCommand;
import com.xpsb.eip.review.ReviewService;
import com.xpsb.eip.web.dto.ReviewQueueResponse;
import com.xpsb.eip.web.dto.ReviewRequest;
import com.xpsb.eip.web.dto.ReviewResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Adapter-in for the review flow (Task 3) — the app's first write endpoint. Thin:
 * maps DTOs to the service command; all invariants (category immutability,
 * PENDING_REVIEW-only, optimistic lock, taxonomy validation) are enforced in
 * {@link ReviewService}, never here.
 *
 * <p>⚠ Pre-deploy gate: this endpoint mutates data and has NO authentication —
 * acceptable on localhost only. Add authn/authz before exposing the app anywhere.
 */
@RestController
@RequestMapping("/api")
public class ReviewController {

    private final ReviewService reviewService;

    public ReviewController(ReviewService reviewService) {
        this.reviewService = reviewService;
    }

    @GetMapping("/review/queue")
    public ReviewQueueResponse queue() {
        List<ReviewQueueResponse.Item> items = reviewService.queue().stream()
                .map(row -> new ReviewQueueResponse.Item(
                        row.getTxnId(), row.getVersion(), row.getTxnDate(), row.getAmount(),
                        row.getDescription(), row.getCategory(), row.getMerchant(),
                        row.getSubcategory(), row.getConfidence()))
                .toList();
        return new ReviewQueueResponse(items.size(), items);
    }

    /** The closed taxonomy (category → valid children) for the UI's dropdowns. */
    @GetMapping("/taxonomy")
    public Map<String, List<String>> taxonomy() {
        return reviewService.taxonomy();
    }

    @PatchMapping("/transactions/{id}/categorization")
    public ReviewResponse review(@PathVariable("id") UUID id, @RequestBody ReviewRequest request) {
        Transaction updated = reviewService.review(id, new ReviewCommand(
                request.action(), request.version(), request.merchant(),
                request.subcategory(), request.category()));
        return new ReviewResponse(
                updated.getTxnId().toString(), updated.getVersion(), updated.getCategory(),
                updated.getMerchant(), updated.getSubcategory(),
                updated.getCategorizationStatus(), updated.getCategorizationSource(),
                updated.getCategorizationConfidence());
    }
}
