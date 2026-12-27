package com.xpsb.eip.review;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.categorization.Status;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.ledger.LedgerService;
import com.xpsb.eip.ledger.PastEntries;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.ReviewQueueProjection;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.UnprocessableException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Reviewing the subcategories the AI wasn't sure of (Phase 13.4 part C): entries with the same
 * suggestion are one group, and a whole group is decided at once.
 *
 * <ul>
 *   <li>Only the subcategory and its categorization fields change. Amount, date and category can't
 *       be reached from here.</li>
 *   <li>Every decision names the entries and the versions the owner saw. One that changed since, or
 *       isn't waiting any more, is left alone, and the others are saved.</li>
 *   <li>{@link #choose} means the owner checked it. {@link #accept} means they took the suggestion
 *       without checking, so the entry stays on record as the AI's.</li>
 * </ul>
 */
@Service
public class ReviewService {

    private final TransactionRepository transactions;
    private final SubcategoryCatalog catalog;

    public ReviewService(TransactionRepository transactions, SubcategoryCatalog catalog) {
        this.transactions = transactions;
        this.catalog = catalog;
    }

    /** One entry as the owner saw it. */
    public record Ref(UUID id, Long version) {}

    /** Entries with the same words, by the rule "same as last time" uses. Date and amount are the latest one's. */
    public record Name(String label, LocalDate lastDate, BigDecimal lastAmount, List<Ref> entries) {}

    /**
     * Entries of one category with the same suggested subcategory, most frequent name first.
     * {@code needsChoice}: there's no suggestion that can be used, so one has to be chosen.
     */
    public record Group(String category, String subcategory, boolean needsChoice, int count, List<Name> names) {}

    /** {@code left}: changed since the owner saw them, so they stay as they are. */
    public record Saved(int saved, int left) {}

    private record Key(String category, String subcategory) {}

    /** What waits for review, biggest group first. */
    @Transactional(readOnly = true)
    public List<Group> groups() {
        Map<Key, List<ReviewQueueProjection>> bySuggestion = new LinkedHashMap<>();
        for (ReviewQueueProjection row : transactions.findReviewQueue()) {
            String usable = usable(row.getCategory(), row.getSubcategory()) ? row.getSubcategory() : null;
            bySuggestion.computeIfAbsent(new Key(row.getCategory(), usable), k -> new ArrayList<>()).add(row);
        }
        return bySuggestion.entrySet().stream()
                .map(e -> new Group(e.getKey().category(), e.getKey().subcategory(),
                        !usable(e.getKey().category(), e.getKey().subcategory()), e.getValue().size(), names(e.getValue())))
                .sorted(Comparator.comparingInt(Group::count).reversed().thenComparing(Group::category)
                        .thenComparing(Group::subcategory, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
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

    /** The owner says these entries, all of one category, are {@code subcategory}. No batch job changes them again. */
    @Transactional
    public Saved choose(List<Ref> entries, String subcategory) {
        List<Transaction> waiting = stillWaiting(entries);
        Set<String> categories = waiting.stream().map(Transaction::getCategory).collect(Collectors.toSet());
        if (categories.size() > 1) {
            throw new UnprocessableException("choose a subcategory for one category at a time");
        }
        String chosen = subcategory == null || subcategory.isBlank() ? null : subcategory.strip();
        for (String category : categories) {
            if (!usable(category, chosen)) {
                throw new UnprocessableException(chosen == null ? "choose a subcategory"
                        : "'" + chosen + "' is not a subcategory of " + category);
            }
        }
        int saved = 0;
        for (Transaction t : waiting) {
            saved += transactions.chooseSubcategory(t.getTxnId().toString(), t.getVersion(), chosen);
        }
        return new Saved(saved, entries.size() - saved);
    }

    /** Takes these entries as suggested, unchecked. One without a usable suggestion keeps waiting. */
    @Transactional
    public Saved accept(List<Ref> entries) {
        int saved = 0;
        for (Transaction t : stillWaiting(entries)) {
            if (usable(t.getCategory(), t.getSubcategory())) {
                saved += transactions.acceptSuggestion(t.getTxnId().toString(), t.getVersion());
            }
        }
        return new Saved(saved, entries.size() - saved);
    }

    // ----------------------------------------------------------------- helpers

    /** A category without subcategories (Rent) takes none; any other needs one of its own. */
    private boolean usable(String category, String subcategory) {
        return subcategory == null ? catalog.allowedFor(category).isEmpty() : catalog.isValid(category, subcategory);
    }

    private static List<Name> names(List<ReviewQueueProjection> newestFirst) {
        Map<String, List<ReviewQueueProjection>> byWords = new LinkedHashMap<>();
        for (ReviewQueueProjection row : newestFirst) {
            String what = row.getDescription();
            // Entries without a name have nothing in common, so each gets its own line.
            String words = what == null || what.isBlank() ? row.getTxnId() : PastEntries.words(what);
            byWords.computeIfAbsent(words, k -> new ArrayList<>()).add(row);
        }
        return byWords.values().stream()
                .sorted(Comparator.comparingInt((List<ReviewQueueProjection> same) -> same.size()).reversed())
                .map(same -> {
                    ReviewQueueProjection last = same.get(0);
                    return new Name(LedgerService.displayLabel(last.getDescription(), last.getAmount(), last.getCategory()),
                            last.getTxnDate(), last.getAmount(),
                            same.stream().map(r -> new Ref(UUID.fromString(r.getTxnId()), r.getVersion())).toList());
                })
                .toList();
    }

    /** The named entries that are still waiting at the version the owner saw. */
    private List<Transaction> stillWaiting(List<Ref> entries) {
        if (entries == null || entries.isEmpty()) {
            throw new BadRequestException("entries are required");
        }
        Map<UUID, Long> seen = new LinkedHashMap<>();
        for (Ref ref : entries) {
            if (ref == null || ref.id() == null || ref.version() == null) {
                throw new BadRequestException("each entry needs its id and the version you read");
            }
            if (seen.put(ref.id(), ref.version()) != null) {
                throw new BadRequestException("the same entry is named twice");
            }
        }
        return transactions.findAllById(seen.keySet()).stream()
                .filter(t -> Status.PENDING_REVIEW.name().equals(t.getCategorizationStatus()))
                .filter(t -> t.getVersion().equals(seen.get(t.getTxnId())))
                .sorted(Comparator.comparing(Transaction::getTxnId))   // two saves at once lock in the same order
                .toList();
    }
}
