package com.xpsb.eip.setaside;

import com.xpsb.eip.repository.SetAsideAmountRepository;
import com.xpsb.eip.repository.SetAsideRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.service.ConflictException;
import com.xpsb.eip.service.NotFoundException;
import com.xpsb.eip.service.UnprocessableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Phase 13.3 set-asides against real Postgres: date-versioned amounts, the balance replay, and
 * the suggestion. "Today" is 2026-12-06; a service at an earlier date stands for a change made
 * back then. All amounts invented. Each test rolls back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
class SetAsideServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 6);
    private static final AtomicInteger REF = new AtomicInteger();

    @Autowired
    private SetAsideRepository setAsides;
    @Autowired
    private SetAsideAmountRepository amounts;
    @Autowired
    private TransactionRepository transactions;
    @Autowired
    private com.xpsb.eip.repository.CategoryBudgetRepository budgets;
    @Autowired
    private DataSource dataSource;

    private JdbcTemplate jdbc;
    private SetAsideService service;

    @BeforeEach
    void setUp() {
        jdbc = new JdbcTemplate(dataSource);
        service = at(TODAY);
    }

    private SetAsideService at(LocalDate day) {
        Clock clock = Clock.fixed(day.atStartOfDay(IST).toInstant(), IST);
        return new SetAsideService(setAsides, amounts, transactions, clock);
    }

    private static SetAsideService.Draft draft(String name, String amount, String target) {
        return new SetAsideService.Draft(name, new BigDecimal(amount), target == null ? null : new BigDecimal(target));
    }

    private void expense(String date, String category, String amount, Long setAsideId) {
        jdbc.update("INSERT INTO transactions (txn_date, amount, category, source, raw_ref, set_aside_id) "
                        + "VALUES (?::date, ?::numeric, ?, 'import', ?, ?)",
                date, amount, category, "test:" + REF.incrementAndGet(), setAsideId);
    }

    private Long idOf(SetAsideService.Overview o, String name) {
        return o.items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow().id();
    }

    private SetAsideService.Item item(String name) {
        return service.overview().items().stream().filter(i -> i.name().equals(name)).findFirst().orElseThrow();
    }

    /** "Phone": ₹4,000 a month from June, ₹5,000 from September. */
    private Long phone() {
        Long id = idOf(at(LocalDate.of(2026, 6, 10)).create(draft("Phone", "4000", "60000")), "Phone");
        at(LocalDate.of(2026, 9, 3)).change(id, draft("Phone", "5000", "60000"));
        return id;
    }

    @Test
    void none_readsEmpty_andNoSuggestionWithoutHistory() {
        SetAsideService.Overview o = service.overview();

        assertThat(o.month()).isEqualTo(YearMonth.of(2026, 12));
        assertThat(o.items()).isEmpty();
        assertThat(o.monthlyTotal()).isEqualByComparingTo("0");
        assertThat(o.suggestion()).isNull();
    }

    @Test
    void balance_addsEveryMonthsAmount_includingAChangeMidWay() {
        phone();

        SetAsideService.Item p = item("Phone");
        // June–August at 4,000, September–December at 5,000.
        assertThat(p.saved()).isEqualByComparingTo("32000");
        assertThat(p.paid()).isEqualByComparingTo("0");
        assertThat(p.balance()).isEqualByComparingTo("32000");
        assertThat(p.monthlyAmount()).isEqualByComparingTo("5000");
        assertThat(p.target()).isEqualByComparingTo("60000");
        assertThat(p.since()).isEqualTo(YearMonth.of(2026, 6));
        assertThat(p.closedFrom()).isNull();
        assertThat(service.overview().monthlyTotal()).isEqualByComparingTo("5000");
        assertThat(service.month(YearMonth.of(2026, 7)).amountTotal()).isEqualByComparingTo("4000");
        assertThat(service.month(YearMonth.of(2026, 5)).amounts()).isEmpty();
    }

    @Test
    void payments_drawTheBalanceDown_andWhatItCantCoverStaysEveryday() {
        Long id = phone();
        expense("2026-10-15", "Shopping & Salon", "10000", id);   // balance then 22,000: covered
        expense("2026-11-20", "Shopping & Salon", "20000", id);   // balance then 17,000: 3,000 not covered
        expense("2026-11-21", "Groceries", "900", null);          // not from a set-aside

        SetAsideService.Item p = item("Phone");
        assertThat(p.paid()).isEqualByComparingTo("27000");
        assertThat(p.balance()).isEqualByComparingTo("5000");     // December's amount
        assertThat(service.month(YearMonth.of(2026, 10)).drawTotal()).isEqualByComparingTo("10000");
        assertThat(service.month(YearMonth.of(2026, 11)).drawTotal()).isEqualByComparingTo("17000");
        assertThat(service.month(YearMonth.of(2026, 11)).draws())
                .containsExactly(new SetAsideService.Line(id, "Phone", new BigDecimal("17000.00")));
        assertThat(service.month(YearMonth.of(2026, 12)).drawTotal()).isEqualByComparingTo("0");
    }

    @Test
    void month_upToADay_leavesOutLaterPayments_andALaterOneChangesNothingBeforeIt() {
        Long id = phone();
        expense("2026-11-10", "Shopping & Salon", "2000", id);
        YearMonth nov = YearMonth.of(2026, 11);
        LocalDate mid = LocalDate.of(2026, 11, 15);
        assertThat(service.month(nov, mid).drawTotal()).isEqualByComparingTo("2000");

        expense("2026-11-20", "Shopping & Salon", "50000", id);   // takes all that's left

        assertThat(service.month(nov, mid).drawTotal()).isEqualByComparingTo("2000");
        assertThat(service.month(nov, mid).drawsByCategory().get("Shopping & Salon")).isEqualByComparingTo("2000");
        assertThat(service.month(nov, LocalDate.of(2026, 11, 9)).draws()).isEmpty();
        assertThat(service.month(nov).drawTotal()).isEqualByComparingTo("27000");   // all of June–November
    }

    @Test
    void monthEnds_sayWhatWasPutInPaidAndLeftBackThen() {
        Long id = phone();
        expense("2026-10-15", "Shopping & Salon", "10000", id);
        at(LocalDate.of(2026, 12, 1)).create(draft("Trip", "1000", null));

        assertThat(service.monthEnds(YearMonth.of(2026, 9)))      // three at 4,000 and one at 5,000
                .containsExactly(end(id, "5000", "0", "17000"));
        assertThat(service.monthEnds(YearMonth.of(2026, 10))).containsExactly(end(id, "5000", "10000", "12000"));
        assertThat(service.monthEnds(YearMonth.of(2026, 5))).isEmpty();
        assertThat(service.monthEnds(YearMonth.of(2026, 12))).extracting(SetAsideService.MonthEnd::name)
                .containsExactly("Phone", "Trip");
        assertThat(service.monthEnds(YearMonth.of(2026, 12)).get(0).balance())
                .isEqualByComparingTo(item("Phone").balance());
    }

    @Test
    void monthEnds_dropAClosedOneOnceItsSpent() {
        Long id = phone();
        service.close(id);                                        // nothing from December on
        expense("2026-12-02", "Shopping & Salon", "27000", id);

        assertThat(service.monthEnds(YearMonth.of(2026, 11))).containsExactly(end(id, "5000", "0", "27000"));
        assertThat(service.monthEnds(YearMonth.of(2026, 12))).containsExactly(end(id, "0", "27000", "0"));
        assertThat(service.monthEnds(YearMonth.of(2027, 1))).isEmpty();
    }

    private static SetAsideService.MonthEnd end(Long id, String added, String paid, String balance) {
        return new SetAsideService.MonthEnd(id, "Phone", new BigDecimal(added).setScale(2), new BigDecimal(paid).setScale(2),
                new BigDecimal(balance).setScale(2));
    }

    @Test
    void aPaymentBeforeTheSetAsideStarted_drawsNothing_andFutureEntriesWait() {
        Long id = phone();
        expense("2026-05-28", "Shopping & Salon", "3000", id);    // before June: nothing put aside yet
        expense("2026-12-20", "Shopping & Salon", "3000", id);    // after today

        assertThat(item("Phone").paid()).isEqualByComparingTo("0");
        assertThat(item("Phone").balance()).isEqualByComparingTo("32000");
    }

    @Test
    void aSecondChangeInTheSameMonth_replacesThatMonthsAmount() {
        Long id = phone();
        service.change(id, draft("Phone", "6000", null));
        service.change(id, draft("New phone", "6500", null));

        SetAsideService.Item p = item("New phone");
        assertThat(p.monthlyAmount()).isEqualByComparingTo("6500");
        assertThat(p.target()).isNull();
        // June–August 4,000, September–November 5,000, December 6,500.
        assertThat(p.saved()).isEqualByComparingTo("33500");
        assertThat(amounts.findBySetAsideIdOrderByEffectiveFromAsc(id)).hasSize(3);
    }

    @Test
    void closing_stopsAmountsFromThisMonth_andHidesItOnceSpent() {
        Long id = phone();
        service.close(id);

        SetAsideService.Item p = item("Phone");
        assertThat(p.monthlyAmount()).isNull();
        assertThat(p.closedFrom()).isEqualTo(YearMonth.of(2026, 12));
        assertThat(p.saved()).isEqualByComparingTo("27000");      // June–November only
        assertThat(service.overview().monthlyTotal()).isEqualByComparingTo("0");
        assertThatThrownBy(() -> service.change(id, draft("Phone", "1000", null)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("closed");
        assertThat(service.payable(id)).isTrue();

        expense("2026-12-02", "Shopping & Salon", "27000", id);
        assertThat(service.overview().items()).isEmpty();
        assertThat(service.payable(id)).isFalse();
        service.close(id);   // closing again changes nothing
    }

    @Test
    void writes_areValidated() {
        assertThatThrownBy(() -> service.create(draft("  ", "1000", null)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("name");
        assertThatThrownBy(() -> service.create(draft("x".repeat(61), "1000", null)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("60");
        assertThatThrownBy(() -> service.create(draft("Trip", "0", null)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("monthly amount");
        assertThatThrownBy(() -> service.create(draft("Trip", "100.555", null)))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("decimal");
        assertThatThrownBy(() -> service.create(draft("Trip", "1000", "-5")))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("target");

        service.create(draft(" Trip ", "1000", null));
        assertThat(item("Trip").name()).isEqualTo("Trip");
        assertThatThrownBy(() -> service.create(draft("trip", "2000", null)))
                .isInstanceOf(ConflictException.class);
        assertThatThrownBy(() -> service.change(999_999L, draft("Trip", "1000", null)))
                .isInstanceOf(NotFoundException.class);
        assertThatThrownBy(() -> service.close(999_999L)).isInstanceOf(NotFoundException.class);
    }

    @Test
    void suggestion_isWhatBigMonthsAddedOverTheTypicalMonth_roundedUpTo500() {
        // Dec 2025 – Nov 2026: Groceries 5,000 and Shopping 3,000 a month, Rent 11,000 (fixed,
        // left out). Two big months: Shopping 15,000 in March, 9,700 in July.
        for (YearMonth m = YearMonth.of(2025, 12); m.isBefore(YearMonth.of(2026, 12)); m = m.plusMonths(1)) {
            String day = m.atDay(10).toString();
            String shopping = m.getMonthValue() == 3 ? "15000" : m.getMonthValue() == 7 ? "9700" : "3000";
            expense(day, "Groceries", "5000", null);
            expense(day, "Shopping & Salon", shopping, null);
            expense(m.atDay(1).toString(), "Rent", "11000", null);
        }
        expense("2026-12-02", "Groceries", "800", null);   // the current month never counts

        // Typical everyday month (June–November medians): 5,000 + 3,000 = 8,000. March ran
        // 12,000 above it and July 6,700: 18,700 over 12 months = 1,558.33 → 2,000.
        SetAsideService.Suggestion s = service.overview().suggestion();
        assertThat(s.months()).isEqualTo(12);
        assertThat(s.monthly()).isEqualByComparingTo("2000");
    }

    @Test
    void suggestion_needsSixFullMonths() {
        for (YearMonth m = YearMonth.of(2026, 7); m.isBefore(YearMonth.of(2026, 12)); m = m.plusMonths(1)) {
            expense(m.atDay(10).toString(), "Groceries", "5000", null);
        }
        assertThat(service.overview().suggestion()).isNull();   // five full months

        expense("2026-06-10", "Groceries", "5000", null);
        assertThat(service.overview().suggestion().months()).isEqualTo(6);
        assertThat(service.overview().suggestion().monthly()).isEqualByComparingTo("0");
    }

    private java.util.UUID entry(String date, String type, String amount) {
        java.util.UUID id = java.util.UUID.randomUUID();
        jdbc.update("INSERT INTO transactions (txn_id, txn_date, amount, txn_type, category, source, raw_ref) "
                        + "VALUES (?, ?::date, ?::numeric, ?, 'Shopping & Salon', 'import', ?)",
                id, date, amount, type, "test:" + REF.incrementAndGet());
        return id;
    }

    @Test
    void assign_movesAnExpenseOntoASetAside_andBack() {
        Long id = phone();
        java.util.UUID txn = entry("2026-12-02", "expense", "6000");

        SetAsideService.Assignment a = service.assign(txn, id);
        assertThat(a.setAsideName()).isEqualTo("Phone");
        assertThat(item("Phone").paid()).isEqualByComparingTo("6000");

        SetAsideService.Assignment back = service.assign(txn, null);
        assertThat(back.setAsideId()).isNull();
        assertThat(item("Phone").paid()).isEqualByComparingTo("0");
    }

    @Test
    void budgetVsActual_leavesOutWhatSetAsidesPaid_andSaysHowMuch() {
        // The owner's call on the PR review: a purchase paid from a set-aside was planned for, so
        // it doesn't count against its category's budget — in the bars, the warnings or the
        // afford check. Shopping & Salon's seeded budget is 12,000.
        Long id = phone();
        expense("2026-11-20", "Shopping & Salon", "29000", id);   // balance then 27,000: 2,000 not covered
        expense("2026-11-21", "Shopping & Salon", "900", null);
        expense("2026-12-02", "Shopping & Salon", "6000", id);    // December's 5,000 covers 5,000 of it
        expense("2026-12-06", "Shopping & Salon", "1200", null);
        com.xpsb.eip.service.SummaryService summary = new com.xpsb.eip.service.SummaryService(
                transactions, budgets, service, Clock.fixed(TODAY.atStartOfDay(IST).toInstant(), IST));

        com.xpsb.eip.service.model.BudgetVsActualItem nov = shopping(summary, YearMonth.of(2026, 11));
        assertThat(nov.fromSetAsides()).isEqualByComparingTo("27000");
        assertThat(nov.actual()).isEqualByComparingTo("2900");             // 29,900 − 27,000
        assertThat(nov.status().name()).isEqualTo("UNDER");

        com.xpsb.eip.service.model.BudgetVsActualItem dec = shopping(summary, YearMonth.of(2026, 12));
        assertThat(dec.fromSetAsides()).isEqualByComparingTo("5000");
        assertThat(dec.actual()).isEqualByComparingTo("2200");             // 7,200 − 5,000
        assertThat(dec.projectedActual()).isEqualByComparingTo("11366.67"); // 2,200 over 6 days, for 31
        assertThat(dec.projectedStatus().name()).isEqualTo("UNDER");
    }

    private static com.xpsb.eip.service.model.BudgetVsActualItem shopping(com.xpsb.eip.service.SummaryService summary,
                                                                          YearMonth month) {
        return summary.budgetVsActual(month).stream()
                .filter(i -> i.category().equals("Shopping & Salon")).findFirst().orElseThrow();
    }

    @Test
    void assign_refusesAnEntryFromBeforeTheSetAsideStarted() {
        // Review fix: nothing was put aside before June, so a May entry can't be paid from Phone.
        // It used to be tagged "from Phone" while its month still counted all of it.
        Long id = phone();
        java.util.UUID may = entry("2026-05-28", "expense", "3000");

        assertThatThrownBy(() -> service.assign(may, id))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("Phone");
        assertThat(jdbc.queryForObject("SELECT set_aside_id FROM transactions WHERE txn_id = ?", Long.class, may))
                .isNull();

        java.util.UUID june = entry("2026-06-02", "expense", "3000");     // the month it started: fine
        assertThat(service.assign(june, id).setAsideId()).isEqualTo(id);

        // The add form's check says the same, in words the screen can show.
        assertThatThrownBy(() -> service.requirePayable("expense", LocalDate.of(2026, 5, 28), id))
                .isInstanceOf(UnprocessableException.class)
                .hasMessage("Your Phone set-aside started in Jun 2026, after this entry's month, so it can't pay for it.");
    }

    @Test
    void aMove_survivesASaveOfTheSameEntryLoadedBeforeIt() {
        // Review fix: the split flow saves the whole entry. A copy loaded before a
        // move must not write the old set-aside back. Since 13.4 a move bumps the version, so
        // that save is refused (409: read it again) rather than merged.
        Long id = phone();
        java.util.UUID txn = entry("2026-12-02", "expense", "6000");
        com.xpsb.eip.domain.Transaction loaded = transactions.findById(txn).orElseThrow();

        service.assign(txn, id);
        loaded.setSplitStatus("NOT_SPLITTABLE");
        assertThatThrownBy(() -> transactions.saveAndFlush(loaded))
                .isInstanceOf(org.springframework.orm.ObjectOptimisticLockingFailureException.class);

        assertThat(jdbc.queryForObject("SELECT set_aside_id FROM transactions WHERE txn_id = ?", Long.class, txn))
                .isEqualTo(id);
    }

    @Test
    void assign_onlyAnExpense_onlyAListedSetAside_onlyAKnownEntry() {
        Long id = phone();
        java.util.UUID sip = entry("2026-12-02", "investment", "6000");
        java.util.UUID expense = entry("2026-12-02", "expense", "6000");

        assertThatThrownBy(() -> service.assign(sip, id))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("expense");
        assertThatThrownBy(() -> service.assign(expense, 999_999L))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("999999");
        assertThatThrownBy(() -> service.assign(java.util.UUID.randomUUID(), id))
                .isInstanceOf(NotFoundException.class);
    }
}
