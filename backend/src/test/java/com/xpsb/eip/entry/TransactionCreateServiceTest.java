package com.xpsb.eip.entry;

import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.split.ExtractedItem;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

class TransactionCreateServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 7, 11);
    private final Clock clock = Clock.fixed(Instant.parse("2026-07-11T10:00:00Z"), ZoneOffset.UTC);

    // Bills has children; Rent has none; Transport has children.
    private final SubcategoryCatalog catalog = category -> Map.of(
            "Bills", Set.of("Insurance", "Subscriptions", "Other"),
            "Transport", Set.of("Fuel", "Ride-hailing", "Other"),
            "Rent", Set.<String>of()
    ).getOrDefault(category, Set.of());

    private final TransactionRepository repo = mock(TransactionRepository.class);
    private final TransactionItemRepository items = mock(TransactionItemRepository.class);
    private final com.xpsb.eip.setaside.SetAsideService setAsides = mock(com.xpsb.eip.setaside.SetAsideService.class);
    private final TransactionCreateService service = new TransactionCreateService(repo, items, catalog, setAsides, clock);

    private static CreateTransactionCommand cmd(BigDecimal amount, LocalDate date, String txnType,
                                                String category, String subcategory, String suggestionSource) {
        return new CreateTransactionCommand(date, amount, txnType, category, subcategory, "Uber", "note", suggestionSource, null, null);
    }

    @Test
    void manualEntry_persistsAppRow_humanConfirmed_humanSource() {
        CreatedTransaction created = service.create(
                cmd(new BigDecimal("240"), TODAY, "expense", "Transport", "Ride-hailing", null));

        assertThat(created.source()).isEqualTo("app");
        assertThat(created.rawRef()).isEqualTo("app:" + created.id());
        assertThat(created.version()).isZero();
        assertThat(created.categorizationStatus()).isEqualTo("HUMAN_CONFIRMED");
        assertThat(created.categorizationSource()).isEqualTo("HUMAN");   // no suggestion accepted

        ArgumentCaptor<String> src = ArgumentCaptor.forClass(String.class);
        verify(repo).insertAppTransaction(eq(created.id().toString()), eq(TODAY), eq(new BigDecimal("240")),
                eq("expense"), eq("Transport"), eq("Ride-hailing"), eq("Uber"), eq("note"),
                src.capture(), eq("app:" + created.id()), isNull());   // no items → split_status null
        assertThat(src.getValue()).isEqualTo("HUMAN");
        verify(items, never()).saveAll(anyList());
    }

    @Test
    void acceptedRuleSuggestion_recordsRuleProvenance_stillHumanConfirmed() {
        CreatedTransaction created = service.create(
                cmd(new BigDecimal("240"), TODAY, "expense", "Transport", "Ride-hailing", "RULE"));

        // The key distinction: a deterministic rule hit is NOT collapsed into LLM.
        assertThat(created.categorizationStatus()).isEqualTo("HUMAN_CONFIRMED");
        assertThat(created.categorizationSource()).isEqualTo("RULE");
    }

    @Test
    void acceptedLlmSuggestion_recordsLlmProvenance_stillHumanConfirmed() {
        CreatedTransaction created = service.create(
                cmd(new BigDecimal("50"), TODAY, "expense", "Bills", "Subscriptions", "LLM"));

        assertThat(created.categorizationStatus()).isEqualTo("HUMAN_CONFIRMED");
        assertThat(created.categorizationSource()).isEqualTo("LLM");
    }

    @Test
    void suggestionSource_isCaseInsensitive() {
        CreatedTransaction created = service.create(
                cmd(new BigDecimal("50"), TODAY, "expense", "Bills", "Other", "rule"));
        assertThat(created.categorizationSource()).isEqualTo("RULE");
    }

    @Test
    void suggestionSourceThatIsNotASuggester_is422_noWrite() {
        // HUMAN is not a suggester; a manual choice omits the field. Garbage is likewise rejected.
        assertThatThrownBy(() -> service.create(cmd(new BigDecimal("10"), TODAY, "expense", "Bills", "Other", "HUMAN")))
                .isInstanceOf(UnprocessableException.class);
        assertThatThrownBy(() -> service.create(cmd(new BigDecimal("10"), TODAY, "expense", "Bills", "Other", "banana")))
                .isInstanceOf(UnprocessableException.class);
        verify(repo, never()).insertAppTransaction(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void anAmountTheDatabaseCannotHold_is422_noWrite() {
        assertThatThrownBy(() -> service.create(cmd(new BigDecimal("10000000000"), TODAY, "expense", "Bills", "Other", null)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("too large");
        verify(repo, never()).insertAppTransaction(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());

        service.create(cmd(new BigDecimal("9999999999.99"), TODAY, "expense", "Bills", "Other", null));
    }

    @Test
    void categoryWithNoChildren_acceptsNullSubcategory() {
        CreatedTransaction created = service.create(
                new CreateTransactionCommand(TODAY, new BigDecimal("15000"), "expense", "Rent", null, "Landlord", "rent", null, null, null));

        assertThat(created.subcategory()).isNull();
        assertThat(created.categorizationStatus()).isEqualTo("HUMAN_CONFIRMED");
    }

    @Test
    void blankOptionalFields_becomeNull() {
        service.create(new CreateTransactionCommand(TODAY, new BigDecimal("10"), "expense", "Bills", "  ", "  ", "  ", null, null, null));

        verify(repo).insertAppTransaction(any(), eq(TODAY), any(), eq("expense"), eq("Bills"),
                eq(null), eq(null), eq(null), any(), any(), any());
    }

    @Test
    void amountZeroOrNegative_is422_noWrite() {
        assertThatThrownBy(() -> service.create(cmd(BigDecimal.ZERO, TODAY, "expense", "Bills", "Other", null)))
                .isInstanceOf(UnprocessableException.class);
        assertThatThrownBy(() -> service.create(cmd(new BigDecimal("-5"), TODAY, "expense", "Bills", "Other", null)))
                .isInstanceOf(UnprocessableException.class);
        verify(repo, never()).insertAppTransaction(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void futureDate_is422() {
        assertThatThrownBy(() -> service.create(cmd(new BigDecimal("10"), TODAY.plusDays(1), "expense", "Bills", "Other", null)))
                .isInstanceOf(UnprocessableException.class);
    }

    @Test
    void todayIsAllowed() {
        service.create(cmd(new BigDecimal("10"), TODAY, "expense", "Bills", "Other", null));
        verify(repo).insertAppTransaction(any(), eq(TODAY), any(), any(), any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void unknownTxnType_is422() {
        assertThatThrownBy(() -> service.create(cmd(new BigDecimal("10"), TODAY, "spend", "Bills", "Other", null)))
                .isInstanceOf(UnprocessableException.class);
    }

    @Test
    void invalidCategory_is422() {
        assertThatThrownBy(() -> service.create(cmd(new BigDecimal("10"), TODAY, "expense", "Nonsense", null, null)))
                .isInstanceOf(UnprocessableException.class);
    }

    @Test
    void subcategoryNotValidForCategory_is422() {
        assertThatThrownBy(() -> service.create(cmd(new BigDecimal("10"), TODAY, "expense", "Bills", "Fuel", null)))
                .isInstanceOf(UnprocessableException.class);
    }

    @Test
    void subcategoryOnAChildlessCategory_is422() {
        assertThatThrownBy(() -> service.create(cmd(new BigDecimal("10"), TODAY, "expense", "Rent", "Anything", null)))
                .isInstanceOf(UnprocessableException.class);
    }

    // --- Phase 5 fast-follow: confirmed line-item split at entry ---

    private static CreateTransactionCommand cmdWithItems(String amount, List<ExtractedItem> items) {
        return new CreateTransactionCommand(TODAY, new BigDecimal(amount), "expense", "Transport",
                null, "Uber", "note", null, items, null);
    }

    @Test
    void balancedItems_persistSplit_parentHumanConfirmed_itemsHumanSourced() {
        List<ExtractedItem> split = List.of(
                new ExtractedItem("petrol", new BigDecimal("220"), "Fuel"),
                new ExtractedItem("cab", new BigDecimal("221"), "Ride-hailing"));

        CreatedTransaction created = service.create(cmdWithItems("441.00", split));

        // parent row carries split_status=HUMAN_CONFIRMED; financial fields untouched by the split
        verify(repo).insertAppTransaction(eq(created.id().toString()), any(), eq(new BigDecimal("441.00")),
                any(), any(), any(), any(), any(), any(), any(), eq("HUMAN_CONFIRMED"));

        ArgumentCaptor<List<com.xpsb.eip.domain.TransactionItem>> saved = ArgumentCaptor.forClass(List.class);
        verify(items).saveAll(saved.capture());
        assertThat(saved.getValue()).hasSize(2).allSatisfy(i -> {
            assertThat(i.getTxnId()).isEqualTo(created.id());
            assertThat(i.getSource()).isEqualTo("HUMAN");
            assertThat(i.getStatus()).isEqualTo("HUMAN_CONFIRMED");
        });
    }

    @Test
    void offBalanceItems_is422_noWrite() {
        List<ExtractedItem> split = List.of(
                new ExtractedItem("petrol", new BigDecimal("220"), null),
                new ExtractedItem("cab", new BigDecimal("220"), null));   // 440 ≠ 441

        assertThatThrownBy(() -> service.create(cmdWithItems("441.00", split)))
                .isInstanceOf(UnprocessableException.class);
        verify(repo, never()).insertAppTransaction(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(items, never()).saveAll(anyList());
    }

    // --- Phase 13.3: paid from a set-aside ---

    @Test
    void paidFromASetAside_isCheckedFirst_thenMarked() {
        CreatedTransaction created = service.create(new CreateTransactionCommand(TODAY, new BigDecimal("6000"), "expense",
                "Shopping & Salon", null, null, "phone case", null, null, 3L));

        verify(setAsides).requirePayable("expense", TODAY, 3L);   // with the date: a set-aside pays only from its first month
        verify(repo).assignSetAside(created.id().toString(), 3L);
    }

    @Test
    void aSetAsideThatCantBePaidFrom_writesNothing() {
        org.mockito.Mockito.doThrow(new UnprocessableException("only an expense can be paid from a set-aside"))
                .when(setAsides).requirePayable("investment", TODAY, 3L);

        assertThatThrownBy(() -> service.create(new CreateTransactionCommand(TODAY, new BigDecimal("6000"), "investment",
                "Investment", null, null, "sip", null, null, 3L)))
                .isInstanceOf(UnprocessableException.class);
        verify(repo, never()).insertAppTransaction(any(), any(), any(), any(), any(), any(), any(), any(), any(), any(), any());
        verify(repo, never()).assignSetAside(any(), any());
    }

    @Test
    void withoutASetAside_nothingIsMarked() {
        service.create(cmd(new BigDecimal("240"), TODAY, "expense", "Transport", "Ride-hailing", null));

        verify(repo, never()).assignSetAside(any(), any());
    }

    // --- Phase 13.4: the same id twice adds one entry ---

    @Test
    void anIdBeingSavedAtThisVeryMoment_is409_notASecondEntry() {
        // Two requests raced: ours inserted nothing, and the other's row isn't readable yet.
        java.util.UUID id = java.util.UUID.randomUUID();
        org.mockito.Mockito.when(repo.findById(id)).thenReturn(java.util.Optional.empty());   // insert returns 0

        assertThatThrownBy(() -> service.create(new CreateTransactionCommand(TODAY, new BigDecimal("37"), "expense",
                "Transport", null, null, "metro", null, null, 3L, id)))
                .isInstanceOf(com.xpsb.eip.service.ConflictException.class);
        verify(repo, never()).assignSetAside(any(), any());
    }
}
