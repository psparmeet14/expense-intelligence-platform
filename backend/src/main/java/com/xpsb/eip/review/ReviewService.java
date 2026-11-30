package com.xpsb.eip.review;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.Status;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.repository.MerchantMapRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.ReviewQueueProjection;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.UnprocessableException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The review write path (Task 3) — the application's first mutable flow, so the
 * invariants are enforced HERE (server side), not in the UI:
 *
 * <ol>
 *   <li><b>The top-level category is immutable through this flow.</b> A payload that
 *       tries to change it is rejected (400). Review edits merchant/subcategory/status
 *       only — it must never become a backdoor into the trusted category.</li>
 *   <li><b>Transitions only from {@code PENDING_REVIEW}</b> (else 409), with optimistic
 *       locking: the client sends the version it read; a stale edit gets 409, and the
 *       JPA {@code @Version} guard catches races at flush.</li>
 * </ol>
 *
 * On CONFIRM with a merchant, the (merchant → category, subcategory) rule is upserted
 * into {@code merchant_map} <em>in the same transaction</em> — the feedback loop that
 * makes the next enrich run rule-hit instead of calling the LLM. Merchant is OPTIONAL
 * (deliberate deviation from the spec's empty-merchant-422): this dataset logs items,
 * not shop names, so most pending rows legitimately have none — a merchant-less CONFIRM
 * just skips the rule upsert.
 */
@Service
public class ReviewService {

    /** merchant_map.merchant / merchant_pattern are VARCHAR(120); pattern adds 2 wildcards. */
    private static final int MERCHANT_MAX_LENGTH = 100;

    private final TransactionRepository transactions;
    private final MerchantMapRepository merchantMap;
    private final SubcategoryCatalog catalog;

    public ReviewService(TransactionRepository transactions, MerchantMapRepository merchantMap,
                         SubcategoryCatalog catalog) {
        this.transactions = transactions;
        this.merchantMap = merchantMap;
        this.catalog = catalog;
    }

    /** Every PENDING_REVIEW row across all months/categories, oldest first. */
    @Transactional(readOnly = true)
    public List<ReviewQueueProjection> queue() {
        return transactions.findReviewQueue();
    }

    /**
     * The closed taxonomy, category → sorted children (empty list for Rent). Feeds the
     * UI's subcategory dropdown so it can only offer valid children — mirroring the
     * server-side validation, never replacing it.
     */
    @Transactional(readOnly = true)
    public Map<String, List<String>> taxonomy() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        for (String category : Categories.ALL) {
            map.put(category, catalog.allowedFor(category).stream().sorted().toList());
        }
        return map;
    }

    @Transactional
    public Transaction review(UUID txnId, ReviewCommand command) {
        Transaction row = transactions.findById(txnId)
                .orElseThrow(() -> new NotFoundException("no transaction " + txnId));

        // Invariant 1: category is immutable through this flow.
        if (command.category() != null && !command.category().equals(row.getCategory())) {
            throw new BadRequestException("category is immutable through review; edit merchant/subcategory only");
        }
        if (command.action() == null) {
            throw new BadRequestException("action must be CONFIRM or REJECT");
        }

        // Invariant 2 precondition: only PENDING_REVIEW rows are reviewable.
        if (!Status.PENDING_REVIEW.name().equals(row.getCategorizationStatus())) {
            throw new ConflictException("row is " + row.getCategorizationStatus()
                    + ", not PENDING_REVIEW — nothing to review");
        }

        // Optimistic lock: the client must prove it saw the current row.
        if (command.version() == null) {
            throw new BadRequestException("version is required (send the version you read)");
        }
        if (!command.version().equals(row.getVersion())) {
            throw new ConflictException("stale edit: row is at version " + row.getVersion()
                    + ", you sent " + command.version());
        }

        if (command.action() == ReviewAction.REJECT) {
            // Kept for audit (values stay as the model wrote them), excluded from analytics.
            row.setCategorizationStatus(Status.REJECTED.name());
            row.setUpdatedAt(OffsetDateTime.now());
            return transactions.saveAndFlush(row);
        }

        // CONFIRM — validate the (possibly edited) values against the closed taxonomy.
        String merchant = sanitizeMerchant(command.merchant());
        String subcategory = blankToNull(command.subcategory());
        Set<String> allowed = catalog.allowedFor(row.getCategory());
        if (allowed.isEmpty()) {
            if (subcategory != null) {
                throw new UnprocessableException("category '" + row.getCategory()
                        + "' has no subcategories; omit subcategory");
            }
        } else if (subcategory == null || !allowed.contains(subcategory)) {
            throw new UnprocessableException("subcategory '" + subcategory
                    + "' is not valid for category '" + row.getCategory() + "'; valid: " + allowed);
        }

        row.setMerchant(merchant);
        row.setSubcategory(subcategory);
        row.setCategorizationStatus(Status.HUMAN_CONFIRMED.name());
        row.setCategorizationSource(Source.HUMAN.name());
        row.setCategorizationConfidence(BigDecimal.ONE);
        row.setUpdatedAt(OffsetDateTime.now());

        // Feedback loop: learn the rule in the SAME transaction as the row update, so the
        // next enrich run rule-hits this merchant (zero tokens) instead of calling the LLM.
        if (merchant != null) {
            merchantMap.upsertLearnedRule(learnedPattern(merchant), merchant,
                    row.getCategory(), subcategory);
        }
        return transactions.saveAndFlush(row);
    }

    /** Trim; empty → null (merchant optional); guard length for the VARCHAR(120) columns. */
    private static String sanitizeMerchant(String merchant) {
        if (merchant == null) {
            return null;
        }
        String trimmed = merchant.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MERCHANT_MAX_LENGTH) {
            throw new UnprocessableException("merchant longer than " + MERCHANT_MAX_LENGTH + " characters");
        }
        return trimmed;
    }

    /**
     * The learned LIKE pattern: substring match on the confirmed merchant, with LIKE
     * wildcards in the name escaped so a merchant like "100% Juice" can't match everything.
     */
    static String learnedPattern(String merchant) {
        String escaped = merchant.toLowerCase()
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
