package com.xpsb.eip.entry;

import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.Status;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.domain.SetAside;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.domain.TransactionItem;
import com.xpsb.eip.repository.SetAsideRepository;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.setaside.SetAsideService;
import com.xpsb.eip.split.SplitStatus;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Fixing an entry after it's saved (Phase 13.4).
 *
 * <ul>
 *   <li>An entry made in the app can be changed in full, under the same {@link EntryRules} as
 *       adding one, or deleted.</li>
 *   <li>An imported entry can change only its subcategory (and what it's paid from, which is
 *       {@link SetAsideService#assign}). Its amount, date and category came from the spreadsheet and
 *       were reconciled against it.</li>
 *   <li>Every write names the version the form read; 409 when the entry has changed since.</li>
 * </ul>
 */
@Service
public class EntryChangeService {

    private static final Set<String> SPLIT = Set.of(SplitStatus.AUTO_CONFIRMED.name(), SplitStatus.HUMAN_CONFIRMED.name());
    private static final Set<String> CONFIRMED = Set.of(Status.AUTO_CONFIRMED.name(), Status.HUMAN_CONFIRMED.name());

    private final TransactionRepository transactions;
    private final TransactionItemRepository transactionItems;
    private final SetAsideRepository setAsideRows;
    private final UserProfileRepository profiles;
    private final SetAsideService setAsides;
    private final EntryRules rules;
    private final Clock clock;

    @Autowired
    public EntryChangeService(TransactionRepository transactions, TransactionItemRepository transactionItems,
                              SetAsideRepository setAsideRows, UserProfileRepository profiles,
                              SubcategoryCatalog catalog, SetAsideService setAsides) {
        this(transactions, transactionItems, setAsideRows, profiles, catalog, setAsides, Clock.systemDefaultZone());
    }

    /** Clock-injecting constructor for deterministic tests. */
    public EntryChangeService(TransactionRepository transactions, TransactionItemRepository transactionItems,
                              SetAsideRepository setAsideRows, UserProfileRepository profiles,
                              SubcategoryCatalog catalog, SetAsideService setAsides, Clock clock) {
        this.transactions = transactions;
        this.transactionItems = transactionItems;
        this.setAsideRows = setAsideRows;
        this.profiles = profiles;
        this.setAsides = setAsides;
        this.rules = new EntryRules(catalog, clock);
        this.clock = clock;
    }

    /**
     * One whole entry, for the form. {@code app}: made in the app, so all of it can be changed.
     * {@code items} are its confirmed split items, empty for a plain entry.
     */
    public record Entry(UUID id, long version, boolean app, LocalDate date, BigDecimal amount, String txnType,
                        String category, String subcategory, String merchant, String description,
                        List<Item> items, Long setAsideId, String setAsideName) {}

    public record Item(Long id, String label, BigDecimal amount, String subcategory) {}

    @Transactional(readOnly = true)
    public Entry get(UUID id) {
        return entry(find(id));
    }

    /**
     * Rewrites an app entry. {@code cmd.items()}: null keeps the split it has, as long as the amount,
     * category and description are the same; otherwise the split goes. Empty means don't split. Two or
     * more replace it.
     */
    @Transactional
    public Entry change(UUID id, Long version, CreateTransactionCommand cmd) {
        Transaction t = find(id);
        requireApp(t, "changed");
        requireVersion(t, version);
        EntryRules.Checked e = rules.check(cmd);
        if (cmd.setAsideId() != null) {
            if (cmd.setAsideId().equals(t.getSetAsideId())) {
                setAsides.requireStarted(e.txnType(), e.date(), cmd.setAsideId());
            } else {
                setAsides.requirePayable(e.txnType(), e.date(), cmd.setAsideId());
            }
        }

        boolean wasSplit = SPLIT.contains(String.valueOf(t.getSplitStatus()));
        boolean sameWhole = e.amount().compareTo(t.getAmount()) == 0 && e.category().equals(t.getCategory())
                && Objects.equals(e.description(), t.getDescription());
        // "No items" is news only for an entry that had some; otherwise it stays as the split job left it.
        boolean keepSplit = sameWhole && !e.split() && (cmd.items() == null || !wasSplit);
        String splitStatus;
        if (e.split()) {
            splitStatus = SplitStatus.HUMAN_CONFIRMED.name();
        } else if (keepSplit) {
            splitStatus = t.getSplitStatus();
        } else {
            // The owner said not to split it: REJECTED, so the split job won't propose it again.
            splitStatus = wasSplit && cmd.items() != null ? SplitStatus.REJECTED.name() : null;
        }
        // Who suggested the category stays on record while the choice itself is unchanged.
        boolean sameChoice = e.category().equals(t.getCategory()) && Objects.equals(e.subcategory(), t.getSubcategory());
        String source = sameChoice && t.getCategorizationSource() != null ? t.getCategorizationSource() : e.source();

        int changed = transactions.updateAppTransaction(id.toString(), version, e.date(), e.amount(), e.txnType(),
                e.category(), e.subcategory(), e.merchant(), e.description(), source, splitStatus, cmd.setAsideId());
        requireChanged(changed);
        if (!keepSplit) {
            transactionItems.deleteAllForTransaction(id);
            transactionItems.saveAll(e.items().stream()
                    .map(i -> new TransactionItem(id, i.label(), i.amount(), i.subcategory(),
                            Source.HUMAN.name(), Status.HUMAN_CONFIRMED.name()))
                    .toList());
        }
        return get(id);
    }

    /**
     * Deletes an app entry for good; what it drew from a set-aside goes back to its balance. Its id is
     * remembered, so a phone that sends it once more doesn't bring it back.
     */
    @Transactional
    public void delete(UUID id, Long version) {
        Transaction t = find(id);
        requireApp(t, "deleted");
        requireVersion(t, version);
        requireChanged(transactions.deleteAppTransaction(id.toString(), version));
        transactions.rememberDeleted(id.toString());
    }

    /**
     * The subcategory of any entry, or of one item of its split ({@code itemId}). It counts as
     * checked by the owner, so it leaves the review queue and no batch job overwrites it.
     */
    @Transactional
    public Entry chooseSubcategory(UUID id, Long version, Long itemId, String subcategory) {
        Transaction t = find(id);
        requireVersion(t, version);
        String chosen = rules.subcategory(t.getCategory(), subcategory);
        if (chosen == null) {
            throw new UnprocessableException("choose a subcategory");
        }
        if (itemId == null) {
            requireChanged(transactions.chooseSubcategory(id.toString(), version, chosen));
        } else {
            if (transactionItems.chooseSubcategory(id, itemId, chosen) == 0) {
                throw new NotFoundException("no item " + itemId + " in this entry");
            }
            requireChanged(transactions.ownSplit(id.toString(), version));
        }
        return get(id);
    }

    /** "Nothing since": everything up to today is logged, so figures are measured to today. */
    @Transactional
    public void caughtUp() {
        profiles.markCaughtUp(LocalDate.now(clock));
    }

    // ----------------------------------------------------------------- helpers

    private Transaction find(UUID id) {
        return transactions.findById(id).orElseThrow(() -> new NotFoundException("this entry is no longer there"));
    }

    private static void requireApp(Transaction t, String what) {
        if (!TransactionCreateService.APP.equals(t.getSource())) {
            throw new UnprocessableException("An imported entry can't be " + what
                    + " here: it came from the spreadsheet. Only its subcategory and what it's paid from can change.");
        }
    }

    private static void requireVersion(Transaction t, Long version) {
        if (version == null) {
            throw new BadRequestException("version is required (send the version you read)");
        }
        if (!version.equals(t.getVersion())) {
            requireChanged(0);
        }
    }

    private static void requireChanged(int rows) {
        if (rows == 0) {
            throw new ConflictException("This entry has changed since you opened it. Close it and open it again.");
        }
    }

    private Entry entry(Transaction t) {
        List<Item> items = !SPLIT.contains(String.valueOf(t.getSplitStatus())) ? List.of()
                : transactionItems.findByTxnIdOrderByItemIdAsc(t.getTxnId()).stream()
                        .filter(i -> CONFIRMED.contains(i.getStatus()))
                        .map(i -> new Item(i.getItemId(), i.getLabel(), i.getAmount(), i.getSubcategory()))
                        .toList();
        String setAsideName = t.getSetAsideId() == null ? null
                : setAsideRows.findById(t.getSetAsideId()).map(SetAside::getName).orElse(null);
        return new Entry(t.getTxnId(), t.getVersion(), TransactionCreateService.APP.equals(t.getSource()),
                t.getTxnDate(), t.getAmount(), t.getTxnType(), t.getCategory(), t.getSubcategory(), t.getMerchant(),
                t.getDescription(), items, t.getSetAsideId(), setAsideName);
    }
}
