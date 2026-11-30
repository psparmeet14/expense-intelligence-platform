package com.xpsb.eip.repository;

import com.xpsb.eip.repository.projection.CategoryTotal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Spec §7 for the credit-card settlement fix: the reclassify UPDATE is idempotent,
 * and a settlement reclassified to 'transfer' drops out of spend analytics
 * (by-category, budget-vs-actual actual) while staying present in the raw row count
 * (still mirrors the sheet). Real Postgres via Testcontainers; own fixture so the
 * existing integration test is untouched.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TransactionReclassifyIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    @Autowired
    private TransactionRepository transactions;

    @Autowired
    private DataSource dataSource;

    private static final String SETTLEMENT_REF = "import:2025-03:Bills:d7";

    /**
     * One month of Bills: a real recurring bill (netflix) + a card settlement +
     * an unrelated Groceries row. Only the settlement should be reclassified.
     */
    private static final String FIXTURE = """
            INSERT INTO transactions (txn_date, amount, category, txn_type, source, raw_ref, description) VALUES
              (DATE '2025-03-03',   199.00, 'Bills',     'expense', 'import', 'import:2025-03:Bills:d3', 'netflix (199)'),
              (DATE '2025-03-07', 18750.40, 'Bills',     'expense', 'import', 'import:2025-03:Bills:d7', 'credit card bill'),
              (DATE '2025-03-01',   500.00, 'Groceries', 'expense', 'import', 'import:2025-03:Groceries:d1', 'veggies');
            """;

    // Mirrors reclassify.py exactly (idempotent: only flips non-transfer rows).
    private static final String RECLASSIFY = """
            UPDATE transactions SET txn_type = 'transfer', updated_at = now()
            WHERE source = 'import' AND raw_ref = ANY(?) AND txn_type <> 'transfer'
            """;

    @BeforeAll
    void seedFixture() throws Exception {
        // Schema comes from Flyway (migrates on context startup); just load the fixture.
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute(FIXTURE);
        }
    }

    private int reclassify(String... refs) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(RECLASSIFY)) {
            ps.setArray(1, c.createArrayOf("varchar", refs));
            return ps.executeUpdate();
        }
    }

    private void setType(String rawRef, String type) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "UPDATE transactions SET txn_type = ? WHERE raw_ref = ?")) {
            ps.setString(1, type);
            ps.setString(2, rawRef);
            ps.executeUpdate();
        }
    }

    private long billsRowCount(String month) throws Exception {
        try (Connection c = dataSource.getConnection();
             PreparedStatement ps = c.prepareStatement(
                     "SELECT count(*) FROM transactions WHERE source='import' "
                             + "AND category='Bills' AND to_char(txn_date,'YYYY-MM') = ?")) {
            ps.setString(1, month);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getLong(1);
            }
        }
    }

    @Test
    void reclassifyIsIdempotent() throws Exception {
        setType(SETTLEMENT_REF, "expense");   // known precondition, order-independent

        assertThat(reclassify(SETTLEMENT_REF)).isEqualTo(1);  // first run flips it
        assertThat(reclassify(SETTLEMENT_REF)).isZero();      // re-run changes nothing
    }

    @Test
    void settlementDropsFromSpendButStaysInRowCount() throws Exception {
        reclassify(SETTLEMENT_REF);   // ensure 'transfer' (idempotent regardless of order)

        // by-category (txn_type='expense'): Bills is netflix only — settlement excluded.
        Map<String, CategoryTotal> byCategory = transactions.expenseTotalsForMonth("2025-03").stream()
                .collect(Collectors.toMap(CategoryTotal::getCategory, Function.identity()));
        assertThat(byCategory.get("Bills").getTotal()).isEqualByComparingTo("199.00");
        assertThat(byCategory.get("Bills").getTxnCount()).isEqualTo(1);

        // budget-vs-actual actual source (expense + investment): Bills still 199, no settlement.
        Map<String, CategoryTotal> forBudget = transactions.categoryTotalsForMonth("2025-03").stream()
                .collect(Collectors.toMap(CategoryTotal::getCategory, Function.identity()));
        assertThat(forBudget.get("Bills").getTotal()).isEqualByComparingTo("199.00");

        // ...but the settlement row is NOT deleted — both Bills rows still mirror the sheet.
        assertThat(billsRowCount("2025-03")).isEqualTo(2);
    }
}
