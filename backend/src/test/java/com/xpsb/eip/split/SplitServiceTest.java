package com.xpsb.eip.split;

import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.domain.TransactionItem;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.review.ReviewAction;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.UnprocessableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SplitService invariants with a stubbed extractor: verdict → persistence mapping, the
 * parent-immutability guard (only split_status is ever written in the batch path), and the
 * review gates (zero balance, taxonomy, optimistic lock, sticky REJECT).
 */
class SplitServiceTest {

    private static final UUID ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    private final TransactionRepository transactions = mock(TransactionRepository.class);
    private final TransactionItemRepository items = mock(TransactionItemRepository.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<ItemExtractor> provider = mock(ObjectProvider.class);

    private final SubcategoryCatalog catalog = category -> Map.of(
            "Eat Out/Order", Set.of("Restaurant", "Snacks/Beverages", "Cafe/Coffee"),
            "Rent", Set.<String>of()
    ).getOrDefault(category, Set.of());

    private SplitService service;
    private List<ExtractedItem> extractorOutput;

    @BeforeEach
    void setUp() {
        when(provider.getIfAvailable()).thenReturn((d, c, s) -> extractorOutput);
        when(items.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));
        when(transactions.updateSplitStatus(any(), anyLong(), any())).thenReturn(1);
        service = new SplitService(transactions, items, catalog, provider);
    }

    // --- batch path ---

    @Test
    void balancedExtraction_autoConfirms_itemsLlmSourced() {
        extractorOutput = List.of(
                new ExtractedItem("lunch", new BigDecimal("30"), "Restaurant"),
                new ExtractedItem("tea", new BigDecimal("30"), null));

        var verdict = service.process(ID.toString(), 3L, "lunch (30) + tea (30)",
                new BigDecimal("60.00"), "Eat Out/Order");

        assertThat(verdict).isEqualTo(SplitValidator.Verdict.VALID);
        verify(items).deleteMachineItems(ID);           // replace, never append
        ArgumentCaptor<List<TransactionItem>> saved = ArgumentCaptor.forClass(List.class);
        verify(items).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(2).allSatisfy(i -> {
            assertThat(i.getSource()).isEqualTo("LLM");
            assertThat(i.getStatus()).isEqualTo("AUTO_CONFIRMED");
            assertThat(i.getTxnId()).isEqualTo(ID);
        });
        verify(transactions).updateSplitStatus(ID.toString(), 3L, "AUTO_CONFIRMED");
    }

    @Test
    void sumMismatch_landsPendingReview_withProposalAttached() {
        extractorOutput = List.of(
                new ExtractedItem("lunch", new BigDecimal("30"), null),
                new ExtractedItem("tea", new BigDecimal("29"), null));   // 59 != 60

        var verdict = service.process(ID.toString(), 3L, "x", new BigDecimal("60"), "Eat Out/Order");

        assertThat(verdict).isEqualTo(SplitValidator.Verdict.NEEDS_REVIEW);
        ArgumentCaptor<List<TransactionItem>> saved = ArgumentCaptor.forClass(List.class);
        verify(items).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(2)
                .allSatisfy(i -> assertThat(i.getStatus()).isEqualTo("PENDING_REVIEW"));
        verify(transactions).updateSplitStatus(ID.toString(), 3L, "PENDING_REVIEW");
    }

    @Test
    void invalidSubcategory_isNulled_andABalancedSplitStillAutoConfirms() {
        // The deliberate calibration: invented subcategory labels are optional metadata —
        // they are nulled, never persisted, and never block an arithmetic-perfect split.
        extractorOutput = List.of(
                new ExtractedItem("lunch", new BigDecimal("30"), "Fuel"),      // not a child of Eat Out
                new ExtractedItem("tea", new BigDecimal("30"), "Cafe/Coffee"));

        var verdict = service.process(ID.toString(), 3L, "x", new BigDecimal("60"), "Eat Out/Order");

        assertThat(verdict).isEqualTo(SplitValidator.Verdict.VALID);
        ArgumentCaptor<List<TransactionItem>> saved = ArgumentCaptor.forClass(List.class);
        verify(items).saveAll(saved.capture());
        assertThat(saved.getValue().get(0).getSubcategory()).isNull();          // Fuel nulled
        assertThat(saved.getValue().get(0).getStatus()).isEqualTo("AUTO_CONFIRMED");
        assertThat(saved.getValue().get(1).getSubcategory()).isEqualTo("Cafe/Coffee");
        verify(transactions).updateSplitStatus(ID.toString(), 3L, "AUTO_CONFIRMED");
    }

    @Test
    void emptyExtraction_marksNotSplittable_noItems() {
        extractorOutput = List.of();

        var verdict = service.process(ID.toString(), 3L, "x", new BigDecimal("60"), "Eat Out/Order");

        assertThat(verdict).isEqualTo(SplitValidator.Verdict.NOT_SPLITTABLE);
        verify(items, never()).saveAll(anyList());
        verify(transactions).updateSplitStatus(ID.toString(), 3L, "NOT_SPLITTABLE");
    }

    @Test
    void aRowChangedSinceItWasListed_isLeftAlone() {
        extractorOutput = List.of(
                new ExtractedItem("lunch", new BigDecimal("30"), null),
                new ExtractedItem("tea", new BigDecimal("30"), null));
        when(transactions.updateSplitStatus(any(), anyLong(), any())).thenReturn(0);

        assertThatThrownBy(() -> service.process(ID.toString(), 3L, "x", new BigDecimal("60"), "Eat Out/Order"))
                .isInstanceOf(ConflictException.class);

        verify(items, never()).deleteMachineItems(any());
        verify(items, never()).saveAll(anyList());
    }

    // --- entry-time suggest (Phase 5 fast-follow) ---

    @Test
    void suggest_sanitizesInvalidSubcategories_dropsBlankItems_readOnly() {
        extractorOutput = List.of(
                new ExtractedItem(" lunch ", new BigDecimal("30"), "Fuel"),        // Fuel ∉ Eat Out → nulled
                new ExtractedItem("tea", new BigDecimal("30"), "Restaurant"),      // valid → kept
                new ExtractedItem("", new BigDecimal("5"), null));                 // blank label → dropped

        var out = service.suggest("lunch (30) + tea (30)", "Eat Out/Order");

        assertThat(out).containsExactly(
                new ExtractedItem("lunch", new BigDecimal("30"), null),
                new ExtractedItem("tea", new BigDecimal("30"), "Restaurant"));
        // read-only: never persisted anything
        verify(items, never()).saveAll(anyList());
        verify(transactions, never()).updateSplitStatus(any(), anyLong(), any());
    }

    @Test
    void suggest_withoutExtractor_isEmpty() {
        when(provider.getIfAvailable()).thenReturn(null);
        assertThat(service.suggest("lunch (30) + tea (30)", "Eat Out/Order")).isEmpty();
    }

    @Test
    void batchPath_neverTouchesTheParentEntity() {
        extractorOutput = List.of(
                new ExtractedItem("a", new BigDecimal("30"), null),
                new ExtractedItem("b", new BigDecimal("30"), null));

        service.process(ID.toString(), 3L, "x", new BigDecimal("60"), "Eat Out/Order");

        // The invariant: the batch writes split_status via the targeted UPDATE and nothing
        // else — no entity load, no save, no chance of mutating financial fields.
        verify(transactions, never()).saveAndFlush(any());
        verify(transactions, never()).save(any());
        verify(transactions, never()).findById(any());
    }

    // --- review path ---

    private Transaction row(String splitStatus, long version) {
        try {
            var ctor = Transaction.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            Transaction t = ctor.newInstance();
            set(t, "txnId", ID);
            set(t, "amount", new BigDecimal("60.00"));
            set(t, "category", "Eat Out/Order");
            set(t, "splitStatus", splitStatus);
            set(t, "version", version);
            when(transactions.findById(ID)).thenReturn(Optional.of(t));
            when(transactions.saveAndFlush(t)).thenReturn(t);
            return t;
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void set(Transaction t, String field, Object value) throws ReflectiveOperationException {
        Field f = Transaction.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(t, value);
    }

    @Test
    void confirm_replacesItemsWithHumanSet_parentHumanConfirmed() {
        row("PENDING_REVIEW", 3);

        Transaction updated = service.review(ID, new SplitReviewCommand(ReviewAction.CONFIRM, 3L, List.of(
                new ExtractedItem("lunch", new BigDecimal("30.00"), "Restaurant"),
                new ExtractedItem("tea", new BigDecimal("30.00"), null))));

        assertThat(updated.getSplitStatus()).isEqualTo("HUMAN_CONFIRMED");
        verify(items).deleteAllForTransaction(ID);      // the human set supersedes everything
        ArgumentCaptor<List<TransactionItem>> saved = ArgumentCaptor.forClass(List.class);
        verify(items).saveAll(saved.capture());
        assertThat(saved.getValue()).allSatisfy(i -> {
            assertThat(i.getSource()).isEqualTo("HUMAN");
            assertThat(i.getStatus()).isEqualTo("HUMAN_CONFIRMED");
        });
    }

    @Test
    void confirm_offBalance_is422_withRemainingInMessage() {
        row("PENDING_REVIEW", 3);

        assertThatThrownBy(() -> service.review(ID, new SplitReviewCommand(ReviewAction.CONFIRM, 3L, List.of(
                new ExtractedItem("lunch", new BigDecimal("30.00"), null),
                new ExtractedItem("tea", new BigDecimal("29.99"), null)))))
                .isInstanceOf(UnprocessableException.class)
                .hasMessageContaining("remaining 0.01");
        verify(items, never()).deleteAllForTransaction(any());
    }

    @Test
    void confirm_singleItem_is422_rejectIsTheRightVerb() {
        row("PENDING_REVIEW", 3);
        assertThatThrownBy(() -> service.review(ID, new SplitReviewCommand(ReviewAction.CONFIRM, 3L,
                List.of(new ExtractedItem("lunch", new BigDecimal("60.00"), null)))))
                .isInstanceOf(UnprocessableException.class)
                .hasMessageContaining("at least 2");
    }

    @Test
    void confirm_invalidSubcategory_is422() {
        row("PENDING_REVIEW", 3);
        assertThatThrownBy(() -> service.review(ID, new SplitReviewCommand(ReviewAction.CONFIRM, 3L, List.of(
                new ExtractedItem("lunch", new BigDecimal("30.00"), "Fuel"),
                new ExtractedItem("tea", new BigDecimal("30.00"), null)))))
                .isInstanceOf(UnprocessableException.class);
    }

    @Test
    void staleVersion_is409() {
        row("PENDING_REVIEW", 5);
        assertThatThrownBy(() -> service.review(ID, new SplitReviewCommand(ReviewAction.CONFIRM, 3L, List.of(
                new ExtractedItem("a", new BigDecimal("30"), null),
                new ExtractedItem("b", new BigDecimal("30"), null)))))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void notPendingReview_is409() {
        row("AUTO_CONFIRMED", 3);
        assertThatThrownBy(() -> service.review(ID, new SplitReviewCommand(ReviewAction.REJECT, 3L, null)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void reject_isSticky_itemsKeptAsRejectedForAudit() {
        row("PENDING_REVIEW", 3);
        TransactionItem proposal = new TransactionItem(ID, "lunch", new BigDecimal("30"), null,
                "LLM", "PENDING_REVIEW");
        when(items.findByTxnIdOrderByItemIdAsc(ID)).thenReturn(List.of(proposal));

        Transaction updated = service.review(ID, new SplitReviewCommand(ReviewAction.REJECT, 3L, null));

        assertThat(updated.getSplitStatus()).isEqualTo("REJECTED");
        assertThat(proposal.getStatus()).isEqualTo("REJECTED");
        verify(items, never()).deleteAllForTransaction(any());   // audit trail preserved
    }
}
