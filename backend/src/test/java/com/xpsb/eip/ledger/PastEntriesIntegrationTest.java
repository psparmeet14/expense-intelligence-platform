package com.xpsb.eip.ledger;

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
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/**
 * Usuals and "same as last time" (Phase 13.4) against real Postgres. "Today" is 2026-12-27, so the
 * 60 days start on 29 October. All entries invented. Each test rolls back.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
class PastEntriesIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final String EATING_OUT = "Eat Out/Order";

    @Autowired
    private DataSource dataSource;

    private JdbcTemplate sql;
    private PastEntries past;

    @BeforeEach
    void setUp() {
        sql = new JdbcTemplate(dataSource);
        past = new PastEntries(new NamedParameterJdbcTemplate(dataSource),
                Clock.fixed(LocalDate.of(2026, 12, 27).atStartOfDay(IST).toInstant(), IST));
    }

    private UUID entry(String date, String amount, String category, String subcategory, String description, String status) {
        UUID id = UUID.randomUUID();
        sql.update("INSERT INTO transactions (txn_id, txn_date, amount, txn_type, category, subcategory, description, "
                + "source, raw_ref, categorization_status) VALUES (?, ?::date, ?::numeric, 'expense', ?, ?, ?, 'import', ?, ?)",
                id, date, amount, category, subcategory, description, "test:" + id, status);
        return id;
    }

    private void coffee(String date, String amount) {
        entry(date, amount, EATING_OUT, "Cafe/Coffee", "filter coffee (" + amount + ")", "HUMAN_CONFIRMED");
    }

    @Test
    void aUsual_isLoggedThreeTimesInSixtyDays() {
        coffee("2026-12-20", "37");
        coffee("2026-12-10", "37");
        coffee("2026-10-28", "37");              // day 61
        assertThat(past.usuals()).isEmpty();     // twice isn't enough

        coffee("2026-10-29", "37");              // day 60
        assertThat(past.usuals()).singleElement().satisfies(u -> {
            assertThat(u.label()).isEqualTo("filter coffee");
            assertThat(u.amount()).isEqualByComparingTo("37");
            assertThat(u.category()).isEqualTo(EATING_OUT);
            assertThat(u.subcategory()).isEqualTo("Cafe/Coffee");
        });
    }

    @Test
    void theMostCommonAmount_orTheLatestOnATie() {
        coffee("2026-12-01", "37");
        coffee("2026-12-02", "37");
        coffee("2026-12-03", "45");
        assertThat(past.usuals().get(0).amount()).isEqualByComparingTo("37");

        coffee("2026-12-04", "45");              // two each now
        assertThat(past.usuals().get(0).amount()).isEqualByComparingTo("45");
    }

    @Test
    void mostFrequentFirst_sixAtMost_andOnlyExpensesWithADescription() {
        for (int day = 1; day <= 7; day++) {                     // seven names, 9, 8, 7 … 3 times
            for (int n = 0; n < 10 - day; n++) {
                entry("2026-12-%02d".formatted(10 + n), "20", "Transport", null, "metro " + day, null);
            }
        }
        for (int n = 0; n < 20; n++) {
            entry("2026-12-15", "50", "Groceries", null, n % 2 == 0 ? null : " ", null);
        }
        sql.update("UPDATE transactions SET txn_type = 'transfer' WHERE description = 'metro 2'");

        assertThat(past.usuals()).extracting(PastEntries.Usual::label)
                .containsExactly("metro 1", "metro 3", "metro 4", "metro 5", "metro 6", "metro 7");
    }

    @Test
    void theItemsOfASplit_countOneByOne() {
        coffee("2026-12-01", "37");
        coffee("2026-12-02", "37");
        UUID both = entry("2026-12-03", "150", EATING_OUT, null, "Filter Coffee (37) + club sandwich (113)", null);
        sql.update("UPDATE transactions SET split_status = 'AUTO_CONFIRMED' WHERE txn_id = ?", both);
        sql.update("INSERT INTO transaction_items (txn_id, label, amount, source, status) VALUES "
                + "(?, 'Filter Coffee', 37, 'LLM', 'AUTO_CONFIRMED'), (?, 'club sandwich', 113, 'LLM', 'AUTO_CONFIRMED')", both, both);

        assertThat(past.usuals()).extracting(PastEntries.Usual::label, PastEntries.Usual::subcategory)
                .containsExactly(tuple("Filter Coffee", "Cafe/Coffee"));   // the latest wording, the last subcategory given
    }

    @Test
    void lastLike_findsTheSameWords_ignoringCaseSpacingAndTheAmount() {
        entry("2026-11-01", "37", "Groceries", null, "filter coffee", null);
        coffee("2026-12-01", "37");

        assertThat(past.lastLike("  Filter   COFFEE (52)")).contains(new PastEntries.Choice(EATING_OUT, "Cafe/Coffee"));
        assertThat(past.lastLike("filter")).isEmpty();                   // the whole description, not a part
        assertThat(past.lastLike("filter coffee beans")).isEmpty();
        assertThat(past.lastLike(" ")).isEmpty();
        assertThat(past.lastLike(null)).isEmpty();
    }

    @Test
    void aGuessNobodyChecked_doesntSpread() {
        entry("2026-12-01", "260", "Transport", "Fuel", "fuel", "PENDING_REVIEW");
        assertThat(past.lastLike("fuel")).contains(new PastEntries.Choice("Transport", null));

        entry("2026-11-01", "260", "Transport", "Fuel", "fuel", "HUMAN_CONFIRMED");
        assertThat(past.lastLike("fuel")).contains(new PastEntries.Choice("Transport", "Fuel"));
    }

    @Test
    void lastLike_takesTheLatestCategory_andNoSubcategoryFromAnother() {
        coffee("2026-11-01", "37");
        entry("2026-12-01", "400", "Groceries", null, "filter coffee", null);   // a bag of it, this time

        assertThat(past.lastLike("filter coffee")).contains(new PastEntries.Choice("Groceries", null));
    }
}
