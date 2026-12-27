package com.xpsb.eip.ledger;

import com.xpsb.eip.service.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Phase 11 ledger against real Postgres. Fixture (each test rolls back):
 * <pre>
 *  2026-12-06  Eat Out    "sandwich (140) + juice (35)"  175  split AUTO_CONFIRMED → sandwich 140, juice 35
 *  2026-12-06  Transport  "fuel (260)"                   260  NOT_SPLITTABLE
 *  2026-12-05  Bills      "card bill (8000)"            8000  transfer
 *  2026-12-05  Investment "index fund (15000)"         15000  investment
 *  2026-11-30  Groceries  "bread, jam (65)"              65  split PENDING_REVIEW (items not shown)
 *  2026-11-29  Shopping   "cloud credits (812.40)"   812.40  never examined
 * </pre>
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
class LedgerServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private static final LocalDate DEC_6 = LocalDate.of(2026, 12, 6);
    private static final LocalDate DEC_5 = LocalDate.of(2026, 12, 5);

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate sql;
    private LedgerService ledger;

    @BeforeEach
    void seed() {
        sql = new JdbcTemplate(dataSource);
        ledger = new LedgerService(new NamedParameterJdbcTemplate(dataSource));

        UUID sandwich = txn("2026-12-06", "175.00", "expense", "Eat Out/Order", "sandwich (140) + juice (35)", "AUTO_CONFIRMED", "d6a");
        item(sandwich, "sandwich", "140.00", "AUTO_CONFIRMED");
        item(sandwich, "juice", "35.00", "AUTO_CONFIRMED");
        txn("2026-12-06", "260.00", "expense", "Transport", "fuel (260)", "NOT_SPLITTABLE", "d6b");
        txn("2026-12-05", "8000.00", "transfer", "Bills", "card bill (8000)", "NOT_SPLITTABLE", "d5a");
        txn("2026-12-05", "15000.00", "investment", "Investment", "index fund (15000)", "NOT_SPLITTABLE", "d5b");
        UUID bread = txn("2026-11-30", "65.00", "expense", "Groceries", "bread, jam (65)", "PENDING_REVIEW", "n30");
        item(bread, "bread", "40.00", "PENDING_REVIEW");
        item(bread, "jam", "20.00", "PENDING_REVIEW");
        txn("2026-11-29", "812.40", "expense", "Shopping & Salon", "cloud credits (812.40)", null, "n29");
    }

    @Test
    void newestFirst_splitItemsReplaceTheirEntry_labelsDropTheRepeatedAmount() {
        LedgerService.Page p = ledger.page(new LedgerService.Query(null, null, null, null, null));

        assertThat(p.lines()).extracting(LedgerService.Line::date, LedgerService.Line::label,
                        LedgerService.Line::amount, LedgerService.Line::splitItem)
                .containsExactly(
                        tuple(DEC_6, "sandwich", new BigDecimal("140.00"), true),
                        tuple(DEC_6, "juice", new BigDecimal("35.00"), true),
                        tuple(DEC_6, "fuel", new BigDecimal("260.00"), false),
                        tuple(DEC_5, "card bill", new BigDecimal("8000.00"), false),
                        tuple(DEC_5, "index fund", new BigDecimal("15000.00"), false),
                        tuple(LocalDate.of(2026, 11, 30), "bread, jam", new BigDecimal("65.00"), false),
                        tuple(LocalDate.of(2026, 11, 29), "cloud credits", new BigDecimal("812.40"), false));
        assertThat(p.lines().get(0).entry()).isEqualTo("sandwich (140) + juice (35)");
        assertThat(p.lines().get(2).entry()).isNull();
        assertThat(p.hasMore()).isFalse();
    }

    @Test
    void totals_countSpendingOnly_investmentSeparately_transfersNeither() {
        LedgerService.Page p = ledger.page(new LedgerService.Query(null, null, null, null, null));

        assertThat(p.count()).isEqualTo(7);
        assertThat(p.totalSpent()).isEqualByComparingTo("1312.40");   // 140 + 35 + 260 + 65 + 812.40
        assertThat(p.totalInvested()).isEqualByComparingTo("15000");
        assertThat(p.dayTotals().get(DEC_6)).isEqualByComparingTo("435");
        assertThat(p.dayTotals().get(DEC_5)).isEqualByComparingTo("0");   // transfer + investment only
    }

    @Test
    void aPageCutMidDay_stillReportsTheWholeDay() {
        LedgerService.Page first = ledger.page(new LedgerService.Query(0, 2, null, null, null));

        assertThat(first.lines()).extracting(LedgerService.Line::label).containsExactly("sandwich", "juice");
        assertThat(first.hasMore()).isTrue();
        assertThat(first.dayTotals().get(DEC_6)).isEqualByComparingTo("435");   // fuel is on page 2

        LedgerService.Page second = ledger.page(new LedgerService.Query(1, 2, null, null, null));
        assertThat(second.lines()).extracting(LedgerService.Line::label).containsExactly("fuel", "card bill");
    }

    @Test
    void filters_monthCategoryAndItemLevelSearch() {
        assertThat(ledger.page(new LedgerService.Query(null, null, YearMonth.of(2026, 11), null, null)).lines())
                .extracting(LedgerService.Line::label).containsExactly("bread, jam", "cloud credits");
        assertThat(ledger.page(new LedgerService.Query(null, null, null, "Eat Out/Order", null)).lines())
                .extracting(LedgerService.Line::label).containsExactly("sandwich", "juice");
        // "juice" finds the juice line, not the sandwich that shared its entry.
        LedgerService.Page juice = ledger.page(new LedgerService.Query(null, null, null, null, "JUICE"));
        assertThat(juice.lines()).extracting(LedgerService.Line::label).containsExactly("juice");
        assertThat(juice.totalSpent()).isEqualByComparingTo("35");
        // Category text isn't searched — the category filter covers it.
        assertThat(ledger.page(new LedgerService.Query(null, null, null, null, "transport")).lines()).isEmpty();
        // LIKE wildcards in the search text are literal.
        assertThat(ledger.page(new LedgerService.Query(null, null, null, null, "%")).lines()).isEmpty();
        assertThat(ledger.page(new LedgerService.Query(null, null, null, null, "_")).lines()).isEmpty();
    }

    @Test
    void searchMatchesAnUnsplitEntrysMerchant_butNotAMerchantSplitItemsInherit() {
        UUID cafe = txn("2026-08-08", "420.00", "expense", "Eat Out/Order", "iced coffee (240) + cookies (180)",
                "AUTO_CONFIRMED", "a8");
        item(cafe, "iced coffee", "240.00", "AUTO_CONFIRMED");
        item(cafe, "cookies", "180.00", "AUTO_CONFIRMED");
        sql.update("UPDATE transactions SET merchant = 'Bean Street Coffee' WHERE txn_id = ?", cafe);
        sql.update("UPDATE transactions SET merchant = 'Highway Fuels' WHERE raw_ref = 'test:d6b'");

        assertThat(ledger.page(new LedgerService.Query(null, null, null, null, "coffee")).lines())
                .extracting(LedgerService.Line::label).containsExactly("iced coffee");
        assertThat(ledger.page(new LedgerService.Query(null, null, null, null, "highway")).lines())
                .extracting(LedgerService.Line::label).containsExactly("fuel");
    }

    @Test
    void invalidRequests_are400() {
        assertThatThrownBy(() -> ledger.page(new LedgerService.Query(-1, null, null, null, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ledger.page(new LedgerService.Query(null, 201, null, null, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ledger.page(new LedgerService.Query(null, 0, null, null, null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ledger.page(new LedgerService.Query(null, null, null, "Coffee", null)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> ledger.page(new LedgerService.Query(null, null, null, null, "x".repeat(101))))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void displayLabel_keepsTextThatIsntJustTheRepeatedAmount() {
        assertThat(LedgerService.displayLabel("fuel (260)", new BigDecimal("260.00"), "Transport")).isEqualTo("fuel");
        assertThat(LedgerService.displayLabel("rent (9,500)", new BigDecimal("9500"), "Rent")).isEqualTo("rent");
        assertThat(LedgerService.displayLabel("fuel (260)", new BigDecimal("200"), "Transport")).isEqualTo("fuel (260)");
        assertThat(LedgerService.displayLabel("deposit (20k + 5k)", new BigDecimal("25000"), "Home")).isEqualTo("deposit (20k + 5k)");
        assertThat(LedgerService.displayLabel(null, new BigDecimal("5"), "Bills")).isEqualTo("Bills");
    }

    private UUID txn(String date, String amount, String type, String category, String description,
                     String splitStatus, String ref) {
        UUID id = UUID.randomUUID();
        sql.update("""
                INSERT INTO transactions (txn_id, txn_date, amount, txn_type, category, description,
                                          source, raw_ref, split_status)
                VALUES (?, ?::date, ?::numeric, ?, ?, ?, 'import', ?, ?)""",
                id, date, amount, type, category, description, "test:" + ref, splitStatus);
        return id;
    }

    private void item(UUID txnId, String label, String amount, String status) {
        sql.update("INSERT INTO transaction_items (txn_id, label, amount, source, status) VALUES (?, ?, ?::numeric, 'LLM', ?)",
                txnId, label, amount, status);
    }

    // Phase 13.3: an entry paid from a set-aside carries its name — on each of a split's items too.
    @Test
    void linesPaidFromASetAside_carryItsName() {
        Long phone = sql.queryForObject(
                "INSERT INTO set_aside (name, started_on) VALUES ('Phone', DATE '2026-06-01') RETURNING id", Long.class);
        sql.update("UPDATE transactions SET set_aside_id = ? WHERE raw_ref IN ('test:d6a', 'test:d6b')", phone);

        List<LedgerService.Line> lines = ledger.page(new LedgerService.Query(0, 50, null, null, null)).lines();

        assertThat(lines).filteredOn(l -> l.date().equals(DEC_6))
                .extracting(LedgerService.Line::label, LedgerService.Line::setAsideId, LedgerService.Line::setAsideName)
                .containsExactlyInAnyOrder(tuple("sandwich", phone, "Phone"), tuple("juice", phone, "Phone"),
                        tuple("fuel", phone, "Phone"));
        assertThat(lines).filteredOn(l -> !l.date().equals(DEC_6))
                .allSatisfy(l -> assertThat(l.setAsideName()).isNull());
    }

    // Phase 13.4: what a tap on the line can do — change all of it (made in the app), or its item.
    @Test
    void linesSayWhetherTheAppMadeThem_andWhichItemTheyAre() {
        sql.update("UPDATE transactions SET source = 'app' WHERE raw_ref IN ('test:d6a', 'test:n29')");

        List<LedgerService.Line> lines = ledger.page(new LedgerService.Query(0, 50, null, null, null)).lines();

        assertThat(lines).filteredOn(LedgerService.Line::app).extracting(LedgerService.Line::label)
                .containsExactly("sandwich", "juice", "cloud credits");
        assertThat(lines).filteredOn(l -> l.itemId() != null).extracting(LedgerService.Line::label)
                .containsExactly("sandwich", "juice");
    }
}
