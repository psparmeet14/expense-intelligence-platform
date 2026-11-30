package com.xpsb.eip.review;

import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.repository.MerchantMapRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.UnprocessableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The two server-enforced invariants (category immutable; PENDING_REVIEW-only
 * transitions + optimistic lock) and the CONFIRM/REJECT semantics, with all
 * collaborators mocked. The entity's trusted fields have no setters by design, so
 * fixtures are built via reflection.
 */
class ReviewServiceTest {

    private static final UUID ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final SubcategoryCatalog catalog = category -> Map.of(
            "Bills", Set.of("Insurance", "Subscriptions", "Other"),
            "Rent", Set.<String>of()
    ).getOrDefault(category, Set.of());

    private TransactionRepository transactions;
    private MerchantMapRepository merchantMap;
    private ReviewService service;

    @BeforeEach
    void setUp() {
        transactions = mock(TransactionRepository.class);
        merchantMap = mock(MerchantMapRepository.class);
        service = new ReviewService(transactions, merchantMap, catalog);
        when(transactions.saveAndFlush(any())).thenAnswer(inv -> inv.getArgument(0));
    }

    private Transaction pendingRow(String category, long version) {
        Transaction row = newTransaction();
        ReflectionTestUtils.setField(row, "txnId", ID);
        ReflectionTestUtils.setField(row, "category", category);
        ReflectionTestUtils.setField(row, "categorizationStatus", "PENDING_REVIEW");
        ReflectionTestUtils.setField(row, "version", version);
        when(transactions.findById(ID)).thenReturn(Optional.of(row));
        return row;
    }

    private static Transaction newTransaction() {
        try {
            var ctor = Transaction.class.getDeclaredConstructor();
            ctor.setAccessible(true);
            return ctor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ReviewCommand confirm(long version, String merchant, String subcategory) {
        return new ReviewCommand(ReviewAction.CONFIRM, version, merchant, subcategory, null);
    }

    @Test
    void confirm_setsHumanFields_andLearnsTheRuleInSameFlow() {
        pendingRow("Bills", 3);

        Transaction updated = service.review(ID, confirm(3, "Netflix", "Subscriptions"));

        assertThat(updated.getCategorizationStatus()).isEqualTo("HUMAN_CONFIRMED");
        assertThat(updated.getCategorizationSource()).isEqualTo("HUMAN");
        assertThat(updated.getCategorizationConfidence()).isEqualByComparingTo("1");
        assertThat(updated.getMerchant()).isEqualTo("Netflix");
        assertThat(updated.getSubcategory()).isEqualTo("Subscriptions");
        verify(merchantMap).upsertLearnedRule("%netflix%", "Netflix", "Bills", "Subscriptions");
    }

    @Test
    void confirmWithoutMerchant_isAllowed_butLearnsNothing() {
        // merchant optional (item-style data); no merchant -> no rule to learn
        pendingRow("Bills", 0);

        Transaction updated = service.review(ID, confirm(0, "  ", "Other"));

        assertThat(updated.getCategorizationStatus()).isEqualTo("HUMAN_CONFIRMED");
        assertThat(updated.getMerchant()).isNull();
        verify(merchantMap, never()).upsertLearnedRule(any(), any(), any(), any());
    }

    @Test
    void categoryChangeAttempt_is400_andWritesNothing() {
        pendingRow("Bills", 0);

        assertThatThrownBy(() -> service.review(ID,
                new ReviewCommand(ReviewAction.CONFIRM, 0L, "X", "Other", "Groceries")))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("immutable");
        verify(transactions, never()).saveAndFlush(any());
        verify(merchantMap, never()).upsertLearnedRule(any(), any(), any(), any());
    }

    @Test
    void sameCategoryEchoedBack_isNotAChange() {
        pendingRow("Bills", 0);

        Transaction updated = service.review(ID,
                new ReviewCommand(ReviewAction.CONFIRM, 0L, null, "Other", "Bills"));

        assertThat(updated.getCategorizationStatus()).isEqualTo("HUMAN_CONFIRMED");
    }

    @Test
    void staleVersion_is409() {
        pendingRow("Bills", 5);

        assertThatThrownBy(() -> service.review(ID, confirm(4, null, "Other")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("stale");
    }

    @Test
    void missingVersion_is400() {
        pendingRow("Bills", 0);

        assertThatThrownBy(() -> service.review(ID,
                new ReviewCommand(ReviewAction.CONFIRM, null, null, "Other", null)))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void nonPendingRow_is409() {
        Transaction row = pendingRow("Bills", 0);
        ReflectionTestUtils.setField(row, "categorizationStatus", "AUTO_CONFIRMED");

        assertThatThrownBy(() -> service.review(ID, confirm(0, null, "Other")))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("AUTO_CONFIRMED");
    }

    @Test
    void invalidSubcategoryForCategory_is422() {
        pendingRow("Bills", 0);

        assertThatThrownBy(() -> service.review(ID, confirm(0, null, "Fuel")))
                .isInstanceOf(UnprocessableException.class);
        verify(merchantMap, never()).upsertLearnedRule(any(), any(), any(), any());
    }

    @Test
    void categoryWithNoChildren_requiresNullSubcategory() {
        pendingRow("Rent", 0);

        Transaction updated = service.review(ID, confirm(0, "Landlord", null));
        assertThat(updated.getSubcategory()).isNull();
        assertThat(updated.getCategorizationStatus()).isEqualTo("HUMAN_CONFIRMED");

        // reset to pending (mocked JPA doesn't bump version) and try an invented child
        ReflectionTestUtils.setField(updated, "categorizationStatus", "PENDING_REVIEW");
        assertThatThrownBy(() -> service.review(ID, confirm(0, "Landlord", "Deposit")))
                .isInstanceOf(UnprocessableException.class);
    }

    @Test
    void reject_keepsModelValuesForAudit_noRuleLearned() {
        Transaction row = pendingRow("Bills", 0);
        row.setMerchant("BadGuess");
        row.setSubcategory("Other");

        Transaction updated = service.review(ID,
                new ReviewCommand(ReviewAction.REJECT, 0L, null, null, null));

        assertThat(updated.getCategorizationStatus()).isEqualTo("REJECTED");
        assertThat(updated.getMerchant()).isEqualTo("BadGuess");   // audit trail intact
        verify(merchantMap, never()).upsertLearnedRule(any(), any(), any(), any());
    }

    @Test
    void unknownId_is404() {
        when(transactions.findById(ID)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.review(ID, confirm(0, null, "Other")))
                .isInstanceOf(NotFoundException.class);
    }

    @Test
    void learnedPattern_escapesLikeWildcards() {
        assertThat(ReviewService.learnedPattern("Netflix")).isEqualTo("%netflix%");
        assertThat(ReviewService.learnedPattern("100% Juice")).isEqualTo("%100\\% juice%");
        assertThat(ReviewService.learnedPattern("A_B")).isEqualTo("%a\\_b%");
    }
}
