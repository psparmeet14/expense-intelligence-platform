package com.xpsb.eip.entry;

import com.xpsb.eip.categorization.enrich.JpaSubcategoryCatalog;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import com.xpsb.eip.repository.SetAsideAmountRepository;
import com.xpsb.eip.repository.SetAsideRepository;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.UserProfileRepository;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.UnprocessableException;
import com.xpsb.eip.setaside.SetAsideService;
import com.xpsb.eip.split.ExtractedItem;
import com.xpsb.eip.split.ItemExtractor;
import com.xpsb.eip.split.SplitRunner;
import com.xpsb.eip.split.SplitService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Fixing an entry (Phase 13.4) against real Postgres: what can change, what a change does to a split
 * or a set-aside, and that nobody overwrites a change they haven't seen. "Today" is 2026-12-27.
 * All amounts invented. Each test rolls back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Import(JpaSubcategoryCatalog.class)
@Testcontainers
class EntryChangeServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 27);
    private static final String EATING_OUT = "Eat Out/Order";

    @Autowired private TransactionRepository transactions;
    @Autowired private TransactionItemRepository items;
    @Autowired private SetAsideRepository setAsideRows;
    @Autowired private SetAsideAmountRepository setAsideAmounts;
    @Autowired private UserProfileRepository profiles;
    @Autowired private SubcategoryCatalog catalog;
    @Autowired private DataSource dataSource;
    @Autowired private PlatformTransactionManager txManager;

    private JdbcTemplate sql;
    private SetAsideService setAsides;
    private TransactionCreateService create;
    private EntryChangeService changes;

    @BeforeEach
    void setUp() {
        sql = new JdbcTemplate(dataSource);
        Clock clock = clock(TODAY);
        setAsides = new SetAsideService(setAsideRows, setAsideAmounts, transactions, clock);
        create = new TransactionCreateService(transactions, items, catalog, setAsides, clock);
        changes = new EntryChangeService(transactions, items, setAsideRows, profiles, catalog, setAsides, clock);
    }

    private static Clock clock(LocalDate day) {
        return Clock.fixed(day.atStartOfDay(IST).toInstant(), IST);
    }

    /** An expense as the form sends it: ₹{@code amount} on {@code date}. */
    private static CreateTransactionCommand form(LocalDate date, String amount, String category, String subcategory,
                                                 String description, List<ExtractedItem> split, Long setAsideId) {
        return new CreateTransactionCommand(date, new BigDecimal(amount), "expense", category, subcategory, null,
                description, null, split, setAsideId);
    }

    private static CreateTransactionCommand coffee(String amount) {
        return form(TODAY, amount, EATING_OUT, null, "filter coffee", null, null);
    }

    private static final List<ExtractedItem> COFFEE_AND_SANDWICH = List.of(
            new ExtractedItem("filter coffee", new BigDecimal("37"), null),
            new ExtractedItem("club sandwich", new BigDecimal("113"), null));

    private UUID split() {
        return create.create(form(TODAY, "150", EATING_OUT, null, "filter coffee (37) + club sandwich (113)",
                COFFEE_AND_SANDWICH, null)).id();
    }

    private UUID imported(String category, String status) {
        UUID id = UUID.randomUUID();
        sql.update("INSERT INTO transactions (txn_id, txn_date, amount, txn_type, category, description, source, raw_ref, "
                + "categorization_status) VALUES (?, DATE '2026-12-02', 260, 'expense', ?, 'fuel (260)', 'import', ?, ?)",
                id, category, "test:" + id, status);
        return id;
    }

    /** A Phone set-aside started in {@code month}, ₹4,000 a month. */
    private Long phone(LocalDate month) {
        Long id = sql.queryForObject("INSERT INTO set_aside (name, started_on) VALUES ('Phone', ?) RETURNING id", Long.class, month);
        sql.update("INSERT INTO set_aside_amount (set_aside_id, effective_from, monthly_amount) VALUES (?, ?, 4000)", id, month);
        return id;
    }

    private long count(String where, Object... args) {
        return sql.queryForObject("SELECT count(*) FROM " + where, Long.class, args);
    }

    // ----------------------------------------------------------------- change

    @Test
    void anAppEntry_canChangeInFull_underTheSameRulesAsAdding() {
        UUID id = create.create(coffee("37")).id();

        EntryChangeService.Entry e = changes.change(id, 0L, new CreateTransactionCommand(TODAY.minusDays(1),
                new BigDecimal("260"), "expense", "Transport", "Fuel", "Corner pump", "fuel", null, null, null));

        assertThat(e.version()).isEqualTo(1);
        assertThat(e.app()).isTrue();
        assertThat(List.of(e.date(), e.txnType(), e.category(), e.subcategory(), e.merchant(), e.description()))
                .containsExactly(TODAY.minusDays(1), "expense", "Transport", "Fuel", "Corner pump", "fuel");
        assertThat(e.amount()).isEqualByComparingTo("260");
        assertThat(changes.get(id)).isEqualTo(e);
        assertThat(count("transactions WHERE raw_ref = 'app:' || txn_id AND source = 'app' "
                + "AND categorization_status = 'HUMAN_CONFIRMED'")).isEqualTo(1);   // still the same app entry

        assertThatThrownBy(() -> changes.change(id, 1L, coffee("0")))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("amount");
        assertThatThrownBy(() -> changes.change(id, 1L, form(TODAY.plusDays(1), "37", EATING_OUT, null, "x", null, null)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("future");
        assertThatThrownBy(() -> changes.change(id, 1L, form(TODAY, "37", EATING_OUT, "Fuel", "x", null, null)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("Fuel");
    }

    /** As the form sends it, type included: the form, or an old copy of it, may have the type wrong. */
    private static CreateTransactionCommand typed(UUID id, String txnType, String category) {
        return new CreateTransactionCommand(TODAY, new BigDecimal("12000"), txnType, category, null, null,
                "index fund", null, null, null, id);
    }

    private String savedType(UUID id) {
        return sql.queryForObject("SELECT txn_type FROM transactions WHERE txn_id = ?", String.class, id);
    }

    @Test
    void moneyOutIsAnInvestment_exactlyWhenItsCategoryIsInvestment() {
        UUID id = UUID.randomUUID();
        create.create(typed(id, "expense", "Investment"));
        assertThat(savedType(id)).isEqualTo("investment");   // else "invested" stays 0 and "spent" is too high

        changes.change(id, 0L, typed(null, "investment", "Groceries"));
        assertThat(savedType(id)).isEqualTo("expense");

        changes.change(id, 1L, typed(null, "expense", "Investment"));
        assertThat(savedType(id)).isEqualTo("investment");
    }

    @Test
    void anInvestmentSentAgainAfterALostReply_isTheSameEntry_notOneWithOtherDetails() {
        UUID id = UUID.randomUUID();
        create.create(typed(id, "expense", "Investment"));
        assertThat(create.create(typed(id, "expense", "Investment")).id()).isEqualTo(id);

        // Saved with the wrong type by the version before, and sent again after the update.
        sql.update("UPDATE transactions SET txn_type = 'expense' WHERE txn_id = ?", id);
        assertThat(create.create(typed(id, "expense", "Investment")).id()).isEqualTo(id);
        assertThat(count("transactions WHERE description = 'index fund'")).isEqualTo(1);
    }

    @Test
    void incomeAndTransfersStayAsChosen_whateverTheCategory() {
        for (String type : List.of("income", "transfer")) {
            UUID id = UUID.randomUUID();
            create.create(typed(id, type, "Investment"));   // e.g. selling a fund
            assertThat(savedType(id)).isEqualTo(type);
        }
    }

    @Test
    void aChangeNamesTheVersionItRead_soNobodyOverwritesWhatTheyHaventSeen() {
        UUID id = create.create(coffee("37")).id();
        changes.change(id, 0L, coffee("45"));

        assertThatThrownBy(() -> changes.change(id, 0L, coffee("99"))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> changes.delete(id, 0L)).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> changes.chooseSubcategory(id, 0L, null, "Cafe/Coffee")).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> changes.change(id, null, coffee("99"))).isInstanceOf(BadRequestException.class);
        assertThat(changes.get(id).amount()).isEqualByComparingTo("45");
    }

    @Test
    void movingAnEntryToASetAside_countsAsAChange() {
        // Otherwise a form opened before the move would quietly undo it on Save.
        Long phone = phone(LocalDate.of(2026, 11, 1));
        UUID id = create.create(coffee("37")).id();
        setAsides.assign(id, phone);

        assertThatThrownBy(() -> changes.change(id, 0L, coffee("45"))).isInstanceOf(ConflictException.class);
        assertThat(changes.get(id).setAsideName()).isEqualTo("Phone");
    }

    @Test
    void whoSuggestedTheCategory_staysOnRecord_untilTheChoiceChanges() {
        UUID id = create.create(new CreateTransactionCommand(TODAY, new BigDecimal("37"), "expense", EATING_OUT,
                "Cafe/Coffee", null, "filter coffee", "LLM", null, null)).id();

        changes.change(id, 0L, form(TODAY, "45", EATING_OUT, "Cafe/Coffee", "filter coffee", null, null));
        assertThat(count("transactions WHERE txn_id = ? AND categorization_source = 'LLM'", id)).isEqualTo(1);

        changes.change(id, 1L, form(TODAY, "45", "Groceries", null, "filter coffee", null, null));
        assertThat(count("transactions WHERE txn_id = ? AND categorization_source = 'HUMAN'", id)).isEqualTo(1);
    }

    // ----------------------------------------------------------------- change: a split

    @Test
    void aSplit_survivesAChangeOfDayOrPlace_butNotOfAmountCategoryOrWords() {
        UUID id = split();
        String words = "filter coffee (37) + club sandwich (113)";

        EntryChangeService.Entry moved = changes.change(id, 0L, form(TODAY.minusDays(2), "150", EATING_OUT, null, words, null, null));
        assertThat(moved.items()).extracting(EntryChangeService.Item::label, i -> i.amount().intValue())
                .containsExactly(tuple("filter coffee", 37), tuple("club sandwich", 113));

        EntryChangeService.Entry dearer = changes.change(id, 1L, form(TODAY.minusDays(2), "160", EATING_OUT, null, words, null, null));
        assertThat(dearer.items()).isEmpty();
        assertThat(count("transaction_items WHERE txn_id = ?", id)).isZero();
        assertThat(count("transactions WHERE txn_id = ? AND split_status IS NULL", id)).isEqualTo(1);
    }

    @Test
    void theForm_canSendANewSplit_orNone() {
        UUID id = split();

        EntryChangeService.Entry resplit = changes.change(id, 0L, form(TODAY, "160", EATING_OUT, null, "coffee and sandwich",
                List.of(new ExtractedItem("filter coffee", new BigDecimal("40"), "Cafe/Coffee"),
                        new ExtractedItem("club sandwich", new BigDecimal("120"), null)), null));
        assertThat(resplit.items()).extracting(EntryChangeService.Item::subcategory).containsExactly("Cafe/Coffee", null);
        assertThat(count("transaction_items WHERE txn_id = ?", id)).isEqualTo(2);

        assertThatThrownBy(() -> changes.change(id, 1L, form(TODAY, "170", EATING_OUT, null, "x", COFFEE_AND_SANDWICH, null)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("split");

        // "Don't split it" is a decision: the split job must not propose it again, even after a later save.
        changes.change(id, 1L, form(TODAY, "160", EATING_OUT, null, "coffee and sandwich", List.of(), null));
        changes.change(id, 2L, form(TODAY, "160", EATING_OUT, null, "coffee and sandwich", List.of(), null));
        assertThat(count("transactions WHERE txn_id = ? AND split_status = 'REJECTED'", id)).isEqualTo(1);
        assertThat(count("transaction_items WHERE txn_id = ?", id)).isZero();
    }

    // ----------------------------------------------------------------- change: paid from a set-aside

    @Test
    void anEntryPaidFromAClosedAndSpentSetAside_canStillBeFixed_butNothingNewCanUseIt() {
        Long phone = phone(LocalDate.of(2026, 11, 1));
        UUID paid = create.create(form(TODAY, "8500", "Shopping & Salon", null, "phnoe", null, phone)).id();
        UUID other = create.create(coffee("37")).id();
        assertThat(setAsides.close(phone).items()).isEmpty();            // closed and spent: no longer listed

        EntryChangeService.Entry fixed = changes.change(paid, 1L, form(TODAY, "8500", "Shopping & Salon", null, "phone", null, phone));
        assertThat(fixed.description()).isEqualTo("phone");
        assertThat(fixed.setAsideName()).isEqualTo("Phone");

        assertThatThrownBy(() -> changes.change(other, 0L, form(TODAY, "37", EATING_OUT, null, "filter coffee", null, phone)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("to pay from");
    }

    @Test
    void anEntryPaidFromASetAside_cantMoveBeforeItStarted_orStopBeingAnExpense() {
        Long phone = phone(LocalDate.of(2026, 12, 1));
        UUID id = create.create(form(TODAY, "3000", "Shopping & Salon", null, "phone case", null, phone)).id();

        assertThatThrownBy(() -> changes.change(id, 1L,
                form(LocalDate.of(2026, 11, 28), "3000", "Shopping & Salon", null, "phone case", null, phone)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("started in Dec 2026");
        assertThatThrownBy(() -> changes.change(id, 1L, new CreateTransactionCommand(TODAY, new BigDecimal("3000"),
                "transfer", "Shopping & Salon", null, null, "phone case", null, null, phone)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("only an expense");

        // Taking it off the set-aside is always allowed.
        assertThat(changes.change(id, 1L, form(LocalDate.of(2026, 11, 28), "3000", "Shopping & Salon", null, "phone case", null, null))
                .setAsideId()).isNull();
    }

    // ----------------------------------------------------------------- delete

    @Test
    void delete_removesTheEntry_andItsSplit_andGivesTheSetAsideItsMoneyBack() {
        Long phone = phone(LocalDate.of(2026, 12, 1));
        UUID paid = create.create(form(TODAY, "3000", "Shopping & Salon", null, "phone case", null, phone)).id();
        assertThat(setAsides.overview().items().get(0).balance()).isEqualByComparingTo("1000");
        UUID split = split();

        changes.delete(paid, 1L);
        changes.delete(split, 0L);

        assertThat(count("transactions")).isZero();
        assertThat(count("transaction_items")).isZero();
        assertThat(setAsides.overview().items().get(0).balance()).isEqualByComparingTo("4000");
        assertThatThrownBy(() -> changes.get(paid)).isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> changes.delete(paid, 1L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void aDeletedEntry_isNotAddedAgain_underItsOwnId() {
        CreateTransactionCommand coffee = new CreateTransactionCommand(TODAY, new BigDecimal("37"), "expense",
                EATING_OUT, null, null, "filter coffee", null, null, null, UUID.randomUUID());
        create.create(coffee);
        changes.delete(coffee.id(), 0L);

        assertThatThrownBy(() -> create.create(coffee)).hasMessageContaining("deleted");
        assertThat(count("transactions")).isZero();

        create.create(coffee("37"));      // the same expense, logged anew
        assertThat(count("transactions")).isEqualTo(1);
    }

    // ----------------------------------------------------------------- imported entries

    @Test
    void anImportedEntry_changesOnlyItsSubcategory() {
        UUID id = imported("Transport", "PENDING_REVIEW");

        assertThatThrownBy(() -> changes.change(id, 0L, coffee("37")))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("spreadsheet");
        assertThatThrownBy(() -> changes.delete(id, 0L))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("spreadsheet");
        assertThat(count("transactions WHERE txn_id = ? AND amount = 260 AND version = 0", id)).isEqualTo(1);

        EntryChangeService.Entry e = changes.chooseSubcategory(id, 0L, null, "Fuel");
        assertThat(e.app()).isFalse();
        assertThat(e.subcategory()).isEqualTo("Fuel");
        assertThat(e.version()).isEqualTo(1);
        // Checked by the owner: out of the review queue, and out of the enrichment job's reach.
        assertThat(count("transactions WHERE txn_id = ? AND categorization_status = 'HUMAN_CONFIRMED' "
                + "AND categorization_source = 'HUMAN'", id)).isEqualTo(1);

        assertThatThrownBy(() -> changes.chooseSubcategory(id, 1L, null, "Cafe/Coffee"))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("Cafe/Coffee");
        assertThatThrownBy(() -> changes.chooseSubcategory(id, 1L, null, " "))
                .isInstanceOf(UnprocessableException.class);
    }

    @Test
    void oneItemOfASplit_canChangeItsSubcategory() {
        UUID id = split();
        UUID other = imported("Transport", null);
        Long coffee = changes.get(id).items().get(0).id();

        EntryChangeService.Entry e = changes.chooseSubcategory(id, 0L, coffee, "Cafe/Coffee");

        assertThat(e.items()).extracting(EntryChangeService.Item::subcategory).containsExactly("Cafe/Coffee", null);
        assertThat(e.subcategory()).isNull();                            // the entry's own is untouched
        assertThat(e.version()).isEqualTo(1);
        assertThatThrownBy(() -> changes.chooseSubcategory(other, 0L, coffee, "Fuel"))
                .isInstanceOf(NotFoundException.class);                  // not that entry's item
    }

    // ----------------------------------------------------------------- adding twice

    @Test
    void theSameIdTwice_addsOneEntry() {
        UUID id = UUID.randomUUID();
        CreateTransactionCommand once = new CreateTransactionCommand(TODAY, new BigDecimal("37"), "expense",
                EATING_OUT, null, null, "filter coffee", null, null, null, id);

        CreatedTransaction first = create.create(once);
        CreatedTransaction again = create.create(once);
        Long phone = phone(LocalDate.of(2026, 12, 1));
        CreateTransactionCommand paid = new CreateTransactionCommand(TODAY, new BigDecimal("500.50"), "expense",
                "Shopping & Salon", " ", "Corner shop", " phone case ", null, null, phone, UUID.randomUUID());
        assertThat(create.create(paid)).isEqualTo(create.create(paid));
        sql.update("DELETE FROM transactions WHERE txn_id = ?", paid.id());

        assertThat(first.id()).isEqualTo(id);
        assertThat(again).isEqualTo(first);
        assertThat(count("transactions")).isEqualTo(1);

        // Corrected after a lost reply: say so, instead of keeping the old amount without a word.
        assertThatThrownBy(() -> create.create(new CreateTransactionCommand(TODAY, new BigDecimal("45"), "expense",
                EATING_OUT, null, null, "filter coffee", null, null, null, id)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already saved");
        assertThat(changes.get(id).amount()).isEqualByComparingTo("37");

        UUID taken = imported("Transport", null);
        assertThatThrownBy(() -> create.create(new CreateTransactionCommand(TODAY, new BigDecimal("37"), "expense",
                EATING_OUT, null, null, "filter coffee", null, null, null, taken))).isInstanceOf(ConflictException.class);
    }

    @Test
    void theSameIdAgain_withAnotherSplit_isRefusedToo() {
        String what = "filter coffee (37) + club sandwich (113)";
        UUID plain = UUID.randomUUID();
        create.create(sent(plain, what, null));
        UUID split = UUID.randomUUID();
        CreatedTransaction first = create.create(sent(split, what, COFFEE_AND_SANDWICH));

        // The split was ticked, unticked or relabelled after a reply went missing.
        assertThatThrownBy(() -> create.create(sent(plain, what, COFFEE_AND_SANDWICH)))
                .isInstanceOf(ConflictException.class).hasMessageContaining("already saved");
        assertThatThrownBy(() -> create.create(sent(split, what, null))).isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> create.create(sent(split, what, List.of(
                new ExtractedItem("filter coffee", new BigDecimal("37"), "Cafe/Coffee"),
                new ExtractedItem("club sandwich", new BigDecimal("113"), null))))).isInstanceOf(ConflictException.class);

        // The very same split is still just a retry, however its amounts are written.
        assertThat(create.create(sent(split, what, List.of(
                new ExtractedItem(" filter coffee ", new BigDecimal("37.00"), null),
                new ExtractedItem("club sandwich", new BigDecimal("113"), " "))))).isEqualTo(first);
        assertThat(create.create(sent(plain, what, List.of()))).isNotNull();
        assertThat(changes.get(plain).items()).isEmpty();
        assertThat(changes.get(split).items()).hasSize(2);
    }

    private static CreateTransactionCommand sent(UUID id, String what, List<ExtractedItem> split) {
        return new CreateTransactionCommand(TODAY, new BigDecimal("150"), "expense", EATING_OUT, null, null, what,
                null, split, null, id);
    }

    @Test
    void anEntryChangedWhileTheSplitJobRuns_keepsTheOwnersSplit() {
        UUID other = create.create(form(TODAY.minusDays(2), "72", EATING_OUT, null, "tea (12) + lunch box (60)", null, null)).id();
        String what = "filter coffee (37) + club sandwich (113)";
        CreatedTransaction mine = create.create(form(TODAY, "150", EATING_OUT, null, what, null, null));
        List<ExtractedItem> owners = List.of(new ExtractedItem("filter coffee", new BigDecimal("47"), null),
                new ExtractedItem("club sandwich", new BigDecimal("113"), null));

        // The job lists both entries first. While it works on the other one, the owner corrects this one.
        ItemExtractor extractor = (description, category, children) -> {
            if (description.equals(what)) {
                return COFFEE_AND_SANDWICH;      // what the job makes of the old words
            }
            changes.change(mine.id(), mine.version(), form(TODAY, "160", EATING_OUT, null,
                    "filter coffee (47) + club sandwich (113)", owners, null));
            return List.of(new ExtractedItem("tea", new BigDecimal("12"), null),
                    new ExtractedItem("lunch box", new BigDecimal("60"), null));
        };
        @SuppressWarnings("unchecked")
        ObjectProvider<ItemExtractor> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(extractor);
        new SplitRunner(transactions, new SplitService(transactions, items, catalog, provider),
                new TransactionTemplate(txManager)).run(new DefaultApplicationArguments());

        assertThat(changes.get(mine.id()).items()).extracting(EntryChangeService.Item::label, i -> i.amount().intValue())
                .containsExactly(tuple("filter coffee", 47), tuple("club sandwich", 113));
        assertThat(splitStatus(mine.id())).isEqualTo("HUMAN_CONFIRMED");
        assertThat(splitStatus(other)).isEqualTo("AUTO_CONFIRMED");     // the rest of the job went on
    }

    private String splitStatus(UUID id) {
        return sql.queryForObject("SELECT split_status FROM transactions WHERE txn_id = ?", String.class, id);
    }

    @Test
    void theVersionHandedBack_isTheOneUndoNeeds() {
        Long phone = phone(LocalDate.of(2026, 12, 1));
        CreatedTransaction plain = create.create(coffee("37"));
        CreatedTransaction paid = create.create(form(TODAY, "500", "Shopping & Salon", null, "phone case", null, phone));

        changes.delete(plain.id(), plain.version());
        changes.delete(paid.id(), paid.version());

        assertThat(count("transactions")).isZero();
    }

    // ----------------------------------------------------------------- nothing since

    @Test
    void nothingSince_marksEverythingUpToTodayAsLogged_untilTheNextGap() {
        create.create(form(LocalDate.of(2026, 12, 19), "37", EATING_OUT, null, "filter coffee", null, null));
        assertThat(transactions.lastEntryOnOrBefore(TODAY)).isEqualTo(LocalDate.of(2026, 12, 19));

        changes.caughtUp();

        assertThat(transactions.lastEntryOnOrBefore(TODAY)).isEqualTo(TODAY);
        assertThat(transactions.lastEntryOnOrBefore(TODAY.plusDays(5))).isEqualTo(TODAY);          // five days on: behind again
        assertThat(transactions.lastEntryOnOrBefore(LocalDate.of(2026, 12, 25)))                  // the clock went back:
                .isEqualTo(LocalDate.of(2026, 12, 19));                                           // a later mark doesn't count
        create.create(coffee("37"));
        sql.update("UPDATE transactions SET txn_date = DATE '2026-12-30' WHERE txn_date = ?", TODAY);
        assertThat(transactions.lastEntryOnOrBefore(LocalDate.of(2026, 12, 31))).isEqualTo(LocalDate.of(2026, 12, 30));
    }

    @Test
    void nothingSince_leavesTheProfileVersionAlone_andSurvivesAProfileSave() {
        com.xpsb.eip.profile.ProfileService profile = new com.xpsb.eip.profile.ProfileService(profiles);
        com.xpsb.eip.domain.UserProfile opened = profile.get();
        Long version = opened.getVersion();
        BigDecimal target = opened.getSavingsTargetPct();

        changes.caughtUp();
        profile.update(new com.xpsb.eip.web.dto.ProfileUpdateRequest(1990, target, null, null, version));
        profiles.flush();

        assertThat(sql.queryForObject("SELECT caught_up_to FROM user_profile", LocalDate.class)).isEqualTo(TODAY);
    }
}
