package com.xpsb.eip.entry;

import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.Status;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.domain.TransactionItem;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.GoneException;
import com.xpsb.eip.setaside.SetAsideService;
import com.xpsb.eip.split.ExtractedItem;
import com.xpsb.eip.split.SplitStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * The in-app create path (Phase 3) — writes a human-confirmed row straight to the DB.
 * Server-side validation is the contract (the form's checks are only UX); see
 * {@link EntryRules}. App rows carry {@code source='app'} + {@code raw_ref='app:'||id}
 * so the loader and reconciliation (both {@code source='import'}-scoped) never touch them.
 */
@Service
public class TransactionCreateService {

    /** {@code transactions.source} of an entry made in the app. */
    static final String APP = "app";

    private final TransactionRepository transactions;
    private final TransactionItemRepository transactionItems;
    private final SetAsideService setAsides;
    private final EntryRules rules;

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
        this.setAsides = setAsides;
        this.rules = new EntryRules(catalog, clock);
    }

    /**
     * Adds the entry. When the form sent an id that is already saved (a double tap, or a retry after
     * a lost reply), the saved entry comes back and nothing is added. 409 if what's saved has other
     * details: the form was corrected after a reply went missing, and must not think it was heard.
     * 410 if it was saved and then deleted: a late retry must not bring it back.
     */
    @Transactional
    public CreatedTransaction create(CreateTransactionCommand cmd) {
        if (cmd.id() != null) {
            Optional<CreatedTransaction> saved = saved(cmd);
            if (saved.isPresent()) {
                return saved.get();
            }
            if (transactions.wasDeleted(cmd.id().toString())) {
                throw new GoneException("This entry was deleted. Close this and add it again.");
            }
        }
        EntryRules.Checked e = rules.check(cmd);

        // Paid from a set-aside (Phase 13.3): an expense, a set-aside that's still listed, and one
        // that had started by the entry's month.
        if (cmd.setAsideId() != null) {
            setAsides.requirePayable(e.txnType(), e.date(), cmd.setAsideId());
        }

        UUID id = cmd.id() != null ? cmd.id() : UUID.randomUUID();
        String rawRef = "app:" + id;
        int added = transactions.insertAppTransaction(id.toString(), e.date(), e.amount(), e.txnType(),
                e.category(), e.subcategory(), e.merchant(), e.description(), e.source(), rawRef,
                e.split() ? SplitStatus.HUMAN_CONFIRMED.name() : null);
        if (added == 0 && cmd.id() != null) {   // the same id was being saved at this very moment
            return saved(cmd).orElseThrow(() -> new ConflictException("this entry is already being saved"));
        }

        long version = 0L;
        if (cmd.setAsideId() != null) {
            transactions.assignSetAside(id.toString(), cmd.setAsideId());
            version = 1L;   // paying from a set-aside is a change of its own
        }

        if (e.split()) {
            // The human confirmed the whole split at entry → HUMAN source, same as the
            // Phase 5 review-confirm path. Never touches the parent's financial fields.
            transactionItems.saveAll(e.items().stream()
                    .map(i -> new TransactionItem(id, i.label(), i.amount(), i.subcategory(),
                            Source.HUMAN.name(), Status.HUMAN_CONFIRMED.name()))
                    .toList());
        }

        return new CreatedTransaction(id, version, APP, rawRef, e.date(), e.category(),
                e.subcategory(), e.merchant(), Status.HUMAN_CONFIRMED.name(), e.source());
    }

    /** The entry already saved under the form's id, if it's this one. */
    private Optional<CreatedTransaction> saved(CreateTransactionCommand cmd) {
        return transactions.findById(cmd.id()).map(t -> {
            if (!APP.equals(t.getSource()) || !sameDetails(t, cmd) || !sameSplit(cmd)) {
                throw new ConflictException("This entry is already saved, with other details. "
                        + "Close this and change it in Activity.");
            }
            return new CreatedTransaction(t.getTxnId(), t.getVersion(), APP, "app:" + t.getTxnId(), t.getTxnDate(),
                    t.getCategory(), t.getSubcategory(), t.getMerchant(), t.getCategorizationStatus(),
                    t.getCategorizationSource());
        });
    }

    private static boolean sameDetails(Transaction t, CreateTransactionCommand cmd) {
        return cmd.amount() != null && cmd.amount().compareTo(t.getAmount()) == 0
                && t.getTxnDate().equals(cmd.date())
                && EntryRules.settledType(t.getTxnType(), t.getCategory())
                        .equals(EntryRules.settledType(cmd.txnType(), cmd.category()))
                && t.getCategory().equals(cmd.category())
                && Objects.equals(t.getSubcategory(), EntryRules.blankToNull(cmd.subcategory()))
                && Objects.equals(t.getMerchant(), EntryRules.blankToNull(cmd.merchant()))
                && Objects.equals(t.getDescription(), EntryRules.blankToNull(cmd.description()))
                && Objects.equals(t.getSetAsideId(), cmd.setAsideId());
    }

    /** Whether the split the form sent is the one it sent before. Items the split job added since don't count. */
    private boolean sameSplit(CreateTransactionCommand cmd) {
        List<ExtractedItem> saved = transactionItems.findByTxnIdOrderByItemIdAsc(cmd.id()).stream()
                .filter(i -> Source.HUMAN.name().equals(i.getSource()))
                .map(i -> new ExtractedItem(i.getLabel(), i.getAmount(), i.getSubcategory())).toList();
        return comparable(saved).equals(comparable(EntryRules.sanitizeItems(cmd.items())));
    }

    /** 37 and 37.00 are the same amount. */
    private static List<ExtractedItem> comparable(List<ExtractedItem> items) {
        return items.stream().map(i -> new ExtractedItem(i.label(),
                i.amount() == null ? null : i.amount().stripTrailingZeros(), i.subcategory())).toList();
    }
}
