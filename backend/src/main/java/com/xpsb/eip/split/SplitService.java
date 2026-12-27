package com.xpsb.eip.split;

import com.xpsb.eip.categorization.Status;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.domain.TransactionItem;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.ReviewQueueProjection;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.UnprocessableException;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Phase 5 orchestration — batch splitting AND the split-review write path, one home so the
 * invariants live in one place:
 *
 * <ol>
 *   <li><b>The parent row is never mutated.</b> This service writes exactly one parent
 *       column — {@code split_status} — plus child rows in {@code transaction_items}.
 *       Amount, category, txn_type, raw_ref, description have no write path here at all;
 *       reconciliation is untouched by construction.</li>
 *   <li><b>The gate is arithmetic, not confidence:</b> {@link SplitValidator}'s exact-sum
 *       check decides AUTO_CONFIRMED vs PENDING_REVIEW. Model confidence is not consulted.</li>
 *   <li><b>Human &gt; model, always:</b> HUMAN_CONFIRMED and REJECTED parents are never
 *       reprocessed (excluded at the query), and machine re-runs delete only LLM items.</li>
 * </ol>
 */
@Service
public class SplitService {

    private final TransactionRepository transactions;
    private final TransactionItemRepository items;
    private final SubcategoryCatalog catalog;
    private final ObjectProvider<ItemExtractor> extractorProvider;   // present under split profile only

    public SplitService(TransactionRepository transactions, TransactionItemRepository items,
                        SubcategoryCatalog catalog, ObjectProvider<ItemExtractor> extractorProvider) {
        this.transactions = transactions;
        this.items = items;
        this.catalog = catalog;
        this.extractorProvider = extractorProvider;
    }

    /**
     * Batch step for one candidate row: extract → gate → persist verdict. Returns the
     * verdict for the runner's tally. Machine items are replaced, never appended.
     *
     * <p>{@code version} is the row's when the batch listed it, which can be minutes ago. If it has
     * changed since, the verdict is about an old amount or description: 409, and nothing is written.
     */
    @Transactional
    public SplitValidator.Verdict process(String txnId, long version, String description, BigDecimal amount,
                                          String category) {
        ItemExtractor extractor = extractorProvider.getIfAvailable();
        if (extractor == null) {
            throw new IllegalStateException("no ItemExtractor available — run under the split profile");
        }
        List<String> children = catalog.allowedFor(category).stream().sorted().toList();
        List<ExtractedItem> extracted = extractor.extract(description, category, children);

        // Invariant 3 is enforced by NULLING, not by review-blocking: an out-of-taxonomy
        // subcategory (the model inventing "Breakfast" etc.) is optional metadata, so it is
        // dropped BEFORE the gate — nothing invalid is ever persisted, and an arithmetic-
        // perfect split still auto-confirms. Deliberate calibration (live sample: 7 of 8
        // review cards were balanced splits blocked only by invented labels). The review
        // queue keeps what it's for: sums that genuinely don't add up.
        List<ExtractedItem> sanitized = extracted.stream()
                .map(e -> e.subcategory() != null && !children.contains(e.subcategory())
                        ? new ExtractedItem(e.label(), e.amount(), null) : e)
                .toList();

        SplitValidator.Verdict verdict = SplitValidator.validate(sanitized, amount, Set.copyOf(children));
        SplitStatus status = switch (verdict) {
            case VALID -> SplitStatus.AUTO_CONFIRMED;
            case NOT_SPLITTABLE -> SplitStatus.NOT_SPLITTABLE;
            case NEEDS_REVIEW -> SplitStatus.PENDING_REVIEW;
        };
        // The parent first: it checks the version, and holds the row until the items are in.
        if (transactions.updateSplitStatus(txnId, version, status.name()) == 0) {
            throw new ConflictException("it changed while the job was running");
        }
        UUID id = UUID.fromString(txnId);
        items.deleteMachineItems(id);
        switch (verdict) {
            case VALID -> items.saveAll(sanitized.stream()
                    .map(e -> new TransactionItem(id, e.label(), e.amount(), e.subcategory(),
                            "LLM", Status.AUTO_CONFIRMED.name()))
                    .toList());
            case NOT_SPLITTABLE -> { }   // nothing to keep
            // Persist the proposal for the human to fix (usually a sum mismatch).
            case NEEDS_REVIEW -> items.saveAll(sanitized.stream()
                    .filter(e -> e.label() != null && !e.label().isBlank()
                            && e.amount() != null && e.amount().signum() > 0)
                    .map(e -> new TransactionItem(id, e.label(), e.amount(), e.subcategory(),
                            "LLM", Status.PENDING_REVIEW.name()))
                    .toList());
        }
        return verdict;
    }

    /**
     * Entry-time split suggestion (Phase 5 fast-follow) — read-only, no DB writes. Extracts the
     * items the description states and sanitizes subcategories against the parent category; the
     * extractor still never sees the amount, so there's no total to game. The caller (form or
     * server create path) checks the exact-sum gate. Degrades to empty when no extractor is wired
     * (keyless boot), so the form simply shows no proposal.
     */
    public List<ExtractedItem> suggest(String description, String category) {
        ItemExtractor extractor = extractorProvider.getIfAvailable();
        if (extractor == null || description == null || description.isBlank()) {
            return List.of();
        }
        List<String> children = catalog.allowedFor(category).stream().sorted().toList();
        return extractor.extract(description, category, children).stream()
                .filter(e -> e.label() != null && !e.label().isBlank()
                        && e.amount() != null && e.amount().signum() > 0)
                .map(e -> e.subcategory() != null && !children.contains(e.subcategory())
                        ? new ExtractedItem(e.label().trim(), e.amount(), null)
                        : new ExtractedItem(e.label().trim(), e.amount(), e.subcategory()))
                .toList();
    }

    /** Split-review queue: PENDING_REVIEW parents, each with its proposed items. */
    @Transactional(readOnly = true)
    public List<QueueEntry> queue() {
        return transactions.findSplitReviewQueue().stream()
                .map(row -> new QueueEntry(row,
                        items.findByTxnIdOrderByItemIdAsc(UUID.fromString(row.getTxnId())).stream()
                                .map(i -> new ExtractedItem(i.getLabel(), i.getAmount(), i.getSubcategory()))
                                .toList()))
                .toList();
    }

    public record QueueEntry(ReviewQueueProjection row, List<ExtractedItem> proposedItems) {
    }

    /**
     * Human decision on a PENDING_REVIEW split. CONFIRM replaces the whole proposal with
     * the human's edited items — accepted only when they pass the SAME gates as the machine
     * (zero balance, ≥2 items, taxonomy). REJECT is sticky: the machine never re-proposes.
     */
    @Transactional
    public Transaction review(UUID txnId, SplitReviewCommand command) {
        Transaction row = transactions.findById(txnId)
                .orElseThrow(() -> new NotFoundException("no transaction " + txnId));

        if (command.action() == null) {
            throw new BadRequestException("action must be CONFIRM or REJECT");
        }
        if (!SplitStatus.PENDING_REVIEW.name().equals(row.getSplitStatus())) {
            throw new ConflictException("split is " + row.getSplitStatus()
                    + ", not PENDING_REVIEW — nothing to review");
        }
        if (command.version() == null) {
            throw new BadRequestException("version is required (send the version you read)");
        }
        if (!command.version().equals(row.getVersion())) {
            throw new ConflictException("stale edit: row is at version " + row.getVersion()
                    + ", you sent " + command.version());
        }

        if (command.action() == com.xpsb.eip.review.ReviewAction.REJECT) {
            // Sticky human verdict; the proposal items are kept for audit, marked REJECTED.
            items.findByTxnIdOrderByItemIdAsc(txnId).forEach(i -> {
                i.setStatus(Status.REJECTED.name());
                items.save(i);
            });
            row.setSplitStatus(SplitStatus.REJECTED.name());
            row.setUpdatedAt(OffsetDateTime.now());
            return transactions.saveAndFlush(row);
        }

        // CONFIRM — human items must pass the exact gates the machine faces.
        List<ExtractedItem> confirmed = command.items();
        if (confirmed == null || confirmed.size() < 2) {
            throw new UnprocessableException("a split needs at least 2 items — use REJECT for 'don't split'");
        }
        Set<String> allowed = catalog.allowedFor(row.getCategory());
        BigDecimal sum = BigDecimal.ZERO;
        for (ExtractedItem item : confirmed) {
            if (item.label() == null || item.label().isBlank()) {
                throw new UnprocessableException("every item needs a label");
            }
            if (item.amount() == null || item.amount().signum() <= 0) {
                throw new UnprocessableException("every item needs a positive amount");
            }
            if (item.subcategory() != null && !allowed.contains(item.subcategory())) {
                throw new UnprocessableException("subcategory '" + item.subcategory()
                        + "' is not valid for category '" + row.getCategory() + "'; valid: " + allowed);
            }
            sum = sum.add(item.amount());
        }
        if (sum.compareTo(row.getAmount()) != 0) {
            throw new UnprocessableException("items must sum to the row amount exactly: items "
                    + sum + " vs row " + row.getAmount() + " (remaining "
                    + row.getAmount().subtract(sum) + ")");
        }

        items.deleteAllForTransaction(txnId);
        items.saveAll(confirmed.stream()
                .map(e -> new TransactionItem(txnId, e.label().trim(), e.amount(), e.subcategory(),
                        "HUMAN", Status.HUMAN_CONFIRMED.name()))
                .toList());
        row.setSplitStatus(SplitStatus.HUMAN_CONFIRMED.name());
        row.setUpdatedAt(OffsetDateTime.now());
        return transactions.saveAndFlush(row);
    }
}
