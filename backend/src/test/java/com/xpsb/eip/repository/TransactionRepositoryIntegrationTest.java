package com.xpsb.eip.repository;

import com.xpsb.eip.repository.projection.CategoryTotal;
import com.xpsb.eip.repository.projection.MonthFlowTotal;
import com.xpsb.eip.repository.projection.TransactionDetailProjection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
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
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spec §6: repository integration tests against a REAL Postgres managed by
 * Testcontainers (not the compose container). Applies the actual
 * db/schema.postgres.sql, loads a tiny synthetic fixture, and asserts the
 * aggregate queries return correct sums.
 *
 * Named *IntegrationTest (not *IT) so `./mvnw test` runs it in one command.
 * Requires Docker; manages its own container lifecycle. ddl-auto stays none —
 * the schema comes from the real SQL file, never Hibernate.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        // Set the dialect explicitly so Hibernate doesn't open a bootstrap
        // connection just to detect it (avoids racing the container's port map).
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)   // lets @BeforeAll use the injected DataSource
class TransactionRepositoryIntegrationTest {

    // waitingFor(listening port): don't return from start() until the mapped
    // port is reachable from the host — Rancher Desktop's port-forwarding lags
    // the container's internal readiness.
    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    @Autowired
    private TransactionRepository transactions;

    @Autowired
    private DataSource dataSource;

    /**
     * Tiny fixture (synthetic — no real data): two expense categories across
     * two months, plus one investment row in Jan only.
     *   2025-01: Groceries 100 + 50 (2 txns), Transport 200 (1 txn), Investment 5000
     *   2025-02: Groceries 300, Transport 400   (no investment → zero-fill case)
     */
    private static final String FIXTURE = """
            INSERT INTO transactions (txn_date, amount, category, txn_type, source) VALUES
              (DATE '2025-01-05', 100.00, 'Groceries',  'expense',    'import'),
              (DATE '2025-01-12',  50.00, 'Groceries',  'expense',    'import'),
              (DATE '2025-01-20', 200.00, 'Transport',  'expense',    'import'),
              (DATE '2025-01-01', 5000.00,'Investment', 'investment', 'import'),
              (DATE '2025-02-08', 300.00, 'Groceries',  'expense',    'import'),
              (DATE '2025-02-15', 400.00, 'Transport',  'expense',    'import');
            """;

    /**
     * Runs once before the read-only tests. The schema comes from Flyway (migrates on
     * context startup); this just loads the fixture via the Spring-managed DataSource.
     * Autocommit persists it for every test method.
     */
    @BeforeAll
    void seedFixture() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute(FIXTURE);
        }
    }

    @Test
    void byCategoryExcludesInvestmentAndSumsPerCategory() {
        Map<String, CategoryTotal> jan = transactions.expenseTotalsForMonth("2025-01").stream()
                .collect(Collectors.toMap(CategoryTotal::getCategory, Function.identity()));

        // Investment must NOT appear in the expense-only view.
        assertThat(jan).containsOnlyKeys("Groceries", "Transport");
        assertThat(jan.get("Groceries").getTotal()).isEqualByComparingTo("150.00");
        assertThat(jan.get("Groceries").getTxnCount()).isEqualTo(2);
        assertThat(jan.get("Transport").getTotal()).isEqualByComparingTo("200.00");
        assertThat(jan.get("Transport").getTxnCount()).isEqualTo(1);
    }

    @Test
    void categoryTotalProjectionMapsAllFields() {
        // The Investment row is present in the expense+investment projection.
        Map<String, CategoryTotal> jan = transactions.categoryTotalsForMonth("2025-01").stream()
                .collect(Collectors.toMap(CategoryTotal::getCategory, Function.identity()));

        assertThat(jan).containsOnlyKeys("Groceries", "Transport", "Investment");
        CategoryTotal investment = jan.get("Investment");
        assertThat(investment.getCategory()).isEqualTo("Investment");
        assertThat(investment.getTotal()).isEqualByComparingTo("5000.00");
        assertThat(investment.getTxnCount()).isEqualTo(1);
    }

    @Test
    void trendReturnsPerMonthPerFlowTotals() {
        Map<String, Map<String, MonthFlowTotal>> byMonth = transactions.monthFlowTotals("2025-01", "2025-02")
                .stream()
                .collect(Collectors.groupingBy(MonthFlowTotal::getYm,
                        Collectors.toMap(MonthFlowTotal::getFlow, Function.identity())));

        // Jan has both flows; expense = 100+50+200 = 350, investment = 5000.
        assertThat(byMonth.get("2025-01").get("expense").getTotal()).isEqualByComparingTo("350.00");
        assertThat(byMonth.get("2025-01").get("investment").getTotal()).isEqualByComparingTo("5000.00");

        // Feb has expense only (700 -> zero-fill for investment is the service's job).
        assertThat(byMonth.get("2025-02").get("expense").getTotal()).isEqualByComparingTo("700.00");
        assertThat(byMonth.get("2025-02")).doesNotContainKey("investment");
    }

    @Test
    void monthsListsDistinctMonthsAscending() {
        assertThat(transactions.months()).containsExactly("2025-01", "2025-02");
    }

    @Test
    void lastEntryOnOrBefore_ignoresRowsDatedAfterToday() {
        // "Today" the 10th of Feb: the 15 Feb row is a pre-filled future entry and doesn't count.
        assertThat(transactions.lastEntryOnOrBefore(LocalDate.of(2025, 2, 10))).isEqualTo(LocalDate.of(2025, 2, 8));
        assertThat(transactions.lastEntryOnOrBefore(LocalDate.of(2025, 2, 15))).isEqualTo(LocalDate.of(2025, 2, 15));
        assertThat(transactions.lastEntryOnOrBefore(LocalDate.of(2024, 12, 31))).isNull();   // nothing yet
    }

    @Test
    void lastEntryOnOrBefore_countsOnlyEverydaySpending() {
        // Review fix: fixed costs (rent, bills, investment…) can be entered ahead, and transfers
        // aren't spending — a Bills row on the 12th, an Investment on the 13th and a transfer on
        // the 14th must not make the data look current. The last everyday expense is the 8th.
        JdbcTemplate sql = new JdbcTemplate(dataSource);   // joins the test's transaction (rolled back)
        sql.update("INSERT INTO transactions (txn_date, amount, category, txn_type, source) VALUES "
                + "(DATE '2025-02-12', 900.00, 'Bills', 'expense', 'manual'),"
                + "(DATE '2025-02-13', 700.00, 'Investment', 'investment', 'manual'),"
                + "(DATE '2025-02-14', 500.00, 'Transport', 'transfer', 'manual')");

        assertThat(transactions.lastEntryOnOrBefore(LocalDate.of(2025, 2, 14))).isEqualTo(LocalDate.of(2025, 2, 8));
    }

    @Test
    void drillDownReturnsOnlyThatCategoryAndMonthChronologically() {
        List<TransactionDetailProjection> jan = transactions.findByCategoryInRange(
                "Groceries", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 2, 1));

        // Only Jan Groceries (not Transport, not Investment, not Feb), in txn_date order.
        assertThat(jan).extracting(TransactionDetailProjection::getTxnDate)
                .containsExactly(LocalDate.of(2025, 1, 5), LocalDate.of(2025, 1, 12));
        assertThat(jan.get(0).getAmount()).isEqualByComparingTo("100.00");
        assertThat(jan.get(1).getAmount()).isEqualByComparingTo("50.00");

        // Month-scoped: Feb Groceries is a separate result of one row.
        List<TransactionDetailProjection> feb = transactions.findByCategoryInRange(
                "Groceries", LocalDate.of(2025, 2, 1), LocalDate.of(2025, 3, 1));
        assertThat(feb).hasSize(1);
        assertThat(feb.get(0).getAmount()).isEqualByComparingTo("300.00");
    }

    @Test
    void drillDownWorksForInvestmentCategory() {
        // Reached from budget-vs-actual — must return the investment rows, not skip them.
        List<TransactionDetailProjection> inv = transactions.findByCategoryInRange(
                "Investment", LocalDate.of(2025, 1, 1), LocalDate.of(2025, 2, 1));

        assertThat(inv).hasSize(1);
        assertThat(inv.get(0).getTxnType()).isEqualTo("investment");
        assertThat(inv.get(0).getAmount()).isEqualByComparingTo("5000.00");
    }
}
