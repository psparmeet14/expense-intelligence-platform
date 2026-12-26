package com.xpsb.eip.entry;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.Status;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.domain.TransactionItem;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.setaside.SetAsideService;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.split.ExtractedItem;
import com.xpsb.eip.split.SplitStatus;
import com.xpsb.eip.split.SplitValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The in-app create path (Phase 3) — writes a human-confirmed row straight to the DB.
 * Server-side validation is the contract (the form's checks are only UX): category is one
 * of the 11, subcategory a valid child (or absent), amount &gt; 0, date not in the future,
 * txn_type a known direction. App rows carry {@code source='app'} + {@code raw_ref='app:'||id}
 * so the loader and reconciliation (both {@code source='import'}-scoped) never touch them.
 */
@Service
public class TransactionCreateService {

    private static final Set<String> VALID_TXN_TYPES = Set.of("expense", "income", "investment", "transfer");

    private final TransactionRepository transactions;
    private final TransactionItemRepository transactionItems;
    private final SubcategoryCatalog catalog;
    private final SetAsideService setAsides;
    private final Clock clock;

    @Autowired
    public TransactionCreateService(TransactionRepository transactions, TransactionItemRepository transactionItems,
                                    SubcategoryCatalog catalog, SetAsideService setAsides) {
        this(transactions, transactionItems, catalog, setAsides, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic future-date tests. */
    public TransactionCreateService(TransactionRepository transactions, TransactionItemRepository transactionItems,
                                    SubcategoryCatalog catalog, SetAsideService setAsides, Clock clock) {
        this.transactions = transactions;
        this.transactionItems = transactionItems;
        this.catalog = catalog;
        this.setAsides = setAsides;
        this.clock = clock;
    }

    @Transactional
    public CreatedTransaction create(CreateTransactionCommand cmd) {
        if (cmd.amount() == null || cmd.amount().signum() <= 0) {
            throw new UnprocessableException("amount must be greater than 0");
        }
        if (cmd.date() == null || cmd.date().isAfter(LocalDate.now(clock))) {
            throw new UnprocessableException("date must not be in the future");
        }
        String txnType = blankToNull(cmd.txnType());
        if (txnType == null || !VALID_TXN_TYPES.contains(txnType)) {
            throw new UnprocessableException("txnType must be one of " + VALID_TXN_TYPES);
        }
        if (!Categories.isValid(cmd.category())) {
            throw new UnprocessableException("category must be one of the " + Categories.ALL.size() + " categories");
        }

        String subcategory = blankToNull(cmd.subcategory());
        Set<String> allowed = catalog.allowedFor(cmd.category());
        if (allowed.isEmpty()) {
            if (subcategory != null) {
                throw new UnprocessableException("category '" + cmd.category() + "' has no subcategories");
            }
        } else if (subcategory != null && !allowed.contains(subcategory)) {
            throw new UnprocessableException(
                    "subcategory '" + subcategory + "' is not valid for category '" + cmd.category() + "'");
        }

        // Paid from a set-aside (Phase 13.3): an expense, a set-aside that's still listed, and one
        // that had started by the entry's month.
        if (cmd.setAsideId() != null) {
            setAsides.requirePayable(txnType, cmd.date(), cmd.setAsideId());
        }

        // Confirmed line items (Phase 5 fast-follow), if the user accepted the entry-time
        // split. The exact-sum gate is re-checked HERE — the form's balance chip is only UX.
        List<ExtractedItem> splitItems = sanitizeItems(cmd.items());
        boolean split = !splitItems.isEmpty();
        if (split && SplitValidator.validate(splitItems, cmd.amount(), allowed) != SplitValidator.Verdict.VALID) {
            throw new UnprocessableException(
                    "split items must be at least 2, sum to the amount exactly, and use valid subcategories");
        }

        // Two orthogonal facts: the row is HUMAN_CONFIRMED (a person chose it), and the
        // origin is preserved — RULE (free, deterministic) vs LLM (a paid model call) vs
        // HUMAN (typed by hand). Collapsing RULE→LLM would lose the rule layer's hit rate.
        String source = resolveSource(cmd.suggestionSource());
        UUID id = UUID.randomUUID();
        String rawRef = "app:" + id;
        String merchant = blankToNull(cmd.merchant());
        String description = blankToNull(cmd.description());
        String splitStatus = split ? SplitStatus.HUMAN_CONFIRMED.name() : null;

        transactions.insertAppTransaction(id.toString(), cmd.date(), cmd.amount(), txnType,
                cmd.category(), subcategory, merchant, description, source, rawRef, splitStatus);

        if (cmd.setAsideId() != null) {
            transactions.assignSetAside(id.toString(), cmd.setAsideId());
        }

        if (split) {
            // The human confirmed the whole split at entry → HUMAN source, same as the
            // Phase 5 review-confirm path. Never touches the parent's financial fields.
            transactionItems.saveAll(splitItems.stream()
                    .map(e -> new TransactionItem(id, e.label(), e.amount(), e.subcategory(),
                            Source.HUMAN.name(), Status.HUMAN_CONFIRMED.name()))
                    .toList());
        }

        return new CreatedTransaction(id, 0L, "app", rawRef, cmd.date(), cmd.category(),
                subcategory, merchant, Status.HUMAN_CONFIRMED.name(), source);
    }

    /** Trim labels, blank→null subcategories; drop wholly-empty item rows the form may send. */
    private static List<ExtractedItem> sanitizeItems(List<ExtractedItem> items) {
        if (items == null) {
            return List.of();
        }
        return items.stream()
                .map(e -> new ExtractedItem(e.label() == null ? null : e.label().trim(),
                        e.amount(), blankToNull(e.subcategory())))
                .filter(e -> !(e.label() == null && e.amount() == null))
                .toList();
    }

    /**
     * Map the accepted-suggestion origin to the stored {@code categorization_source}.
     * Absent → HUMAN (manual choice). {@code RULE}/{@code LLM} are preserved as-is (a human
     * still confirmed them — that lives in {@code categorization_status}). Any other value is
     * a contract violation (HUMAN is not a suggester; a manual choice omits the field).
     */
    private static String resolveSource(String suggestionSource) {
        String s = blankToNull(suggestionSource);
        if (s == null) {
            return Source.HUMAN.name();
        }
        if (Source.RULE.name().equalsIgnoreCase(s)) {
            return Source.RULE.name();
        }
        if (Source.LLM.name().equalsIgnoreCase(s)) {
            return Source.LLM.name();
        }
        throw new UnprocessableException(
                "suggestionSource must be RULE or LLM when present (omit it for a manual choice)");
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
