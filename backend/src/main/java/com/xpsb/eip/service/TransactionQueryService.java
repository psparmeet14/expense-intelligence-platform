package com.xpsb.eip.service;

import com.xpsb.eip.domain.TransactionItem;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.TransactionDetailProjection;
import com.xpsb.eip.service.model.CategoryTransactions;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Row-level detail reads (spec §1: kept OFF SummaryService, which stays
 * "aggregation + business math"). Filters by month+category and maps the
 * projection to the allow-listed model; almost no business logic, by design.
 */
@Service
@Transactional(readOnly = true)
public class TransactionQueryService {

    /** Only splits a human stands behind (or the sum gate proved) render in the drawer. */
    private static final Set<String> TRUSTED_ITEM_STATUSES = Set.of("AUTO_CONFIRMED", "HUMAN_CONFIRMED");

    private final TransactionRepository transactions;
    private final TransactionItemRepository items;

    public TransactionQueryService(TransactionRepository transactions, TransactionItemRepository items) {
        this.transactions = transactions;
        this.items = items;
    }

    /** All types (spec §1 default). Convenience for callers that don't filter. */
    public CategoryTransactions transactionsFor(YearMonth month, String category) {
        return transactionsFor(month, category, null);
    }

    /** No review-status filter. */
    public CategoryTransactions transactionsFor(YearMonth month, String category, String txnType) {
        return transactionsFor(month, category, txnType, null);
    }

    /**
     * All transactions for a category within a month, chronological. When
     * {@code txnType} is null/blank, returns every row regardless of type (spec
     * §1 — must also work for the Investment line); when set, restricts to that
     * type so a spend drawer (txnType='expense') matches the category breakdown.
     * When {@code status} is set it further restricts to that {@code categorization_status}
     * (the headless review queue, §8), matched case-insensitively against the stored
     * enum name. Unknown category / empty month → an empty result, not an error.
     */
    public CategoryTransactions transactionsFor(YearMonth month, String category, String txnType, String status) {
        if (category == null || category.isBlank()) {
            throw new BadRequestException("category must not be blank");
        }
        LocalDate start = month.atDay(1);
        LocalDate end = month.plusMonths(1).atDay(1);
        boolean hasType = txnType != null && !txnType.isBlank();
        boolean hasStatus = status != null && !status.isBlank();

        List<TransactionDetailProjection> rows;
        if (hasStatus) {
            String normalizedStatus = status.trim().toUpperCase();
            rows = hasType
                    ? transactions.findByCategoryAndTypeAndStatusInRange(category, txnType, normalizedStatus, start, end)
                    : transactions.findByCategoryAndStatusInRange(category, normalizedStatus, start, end);
        } else {
            rows = hasType
                    ? transactions.findByCategoryAndTypeInRange(category, txnType, start, end)
                    : transactions.findByCategoryInRange(category, start, end);
        }

        // Phase 5: nest confirmed line items under split parents (one IN fetch, grouped).
        // The txn_id is used ONLY for this join — it never reaches the response DTO.
        Map<String, List<CategoryTransactions.LineItem>> lineItems = lineItemsFor(rows);

        List<CategoryTransactions.Item> items = rows.stream()
                .map(p -> toItem(p, lineItems.getOrDefault(p.getTxnId(), List.of())))
                .toList();

        BigDecimal total = items.stream()
                .map(CategoryTransactions.Item::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        return new CategoryTransactions(total, items.size(), items);
    }

    /** txnId(text) → confirmed line items, for the rows whose split_status says items exist. */
    private Map<String, List<CategoryTransactions.LineItem>> lineItemsFor(List<TransactionDetailProjection> rows) {
        // NB: split_status is NULL for most rows, and Set.of(...).contains(null) throws —
        // the null-check is load-bearing, not style.
        List<UUID> splitIds = rows.stream()
                .filter(p -> p.getSplitStatus() != null && TRUSTED_ITEM_STATUSES.contains(p.getSplitStatus()))
                .map(p -> UUID.fromString(p.getTxnId()))
                .toList();
        if (splitIds.isEmpty()) {
            return Map.of();
        }
        return items.findByTxnIdInAndStatusInOrderByItemIdAsc(splitIds, TRUSTED_ITEM_STATUSES).stream()
                .collect(Collectors.groupingBy(
                        i -> i.getTxnId().toString(),
                        Collectors.mapping(
                                (TransactionItem i) -> new CategoryTransactions.LineItem(
                                        i.getLabel(), i.getAmount(), i.getSubcategory()),
                                Collectors.toList())));
    }

    private static CategoryTransactions.Item toItem(TransactionDetailProjection p,
                                                    List<CategoryTransactions.LineItem> lineItems) {
        return new CategoryTransactions.Item(
                p.getTxnDate(), p.getAmount(), p.getTxnType(),
                p.getSubcategory(), p.getMerchant(), p.getDescription(),
                p.getCategorizationStatus(), lineItems);
    }
}
