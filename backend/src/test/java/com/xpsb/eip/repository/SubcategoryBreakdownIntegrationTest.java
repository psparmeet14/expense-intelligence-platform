package com.xpsb.eip.repository;

import com.xpsb.eip.repository.projection.SubcategoryTotal;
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
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 2.5 trust-CASE bucketing against a real Postgres (schema via Flyway):
 * AUTO/HUMAN_CONFIRMED labels count under their subcategory; PENDING_REVIEW,
 * REJECTED and never-enriched rows keep their AMOUNTS but bucket to null; the
 * txnType variant filters flows; the split always sums to the category total.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SubcategoryBreakdownIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    @Autowired private TransactionRepository transactions;
    @Autowired private DataSource dataSource;

    /**
     * Jan-2025 Groceries: trusted Meat/Dairy 100+50, trusted Supermarket 200,
     * PENDING 40 (label must NOT count), REJECTED 30 (label must NOT count),
     * never-enriched 20 — null bucket = 40+30+20 = 90. Plus one investment-flow row
     * (999) that only the untyped query may see, and one Feb row that no Jan query sees.
     */
    private static final String FIXTURE = """
            INSERT INTO transactions (txn_date, amount, category, txn_type, source, subcategory, categorization_status) VALUES
              (DATE '2025-01-05', 100.00, 'Groceries', 'expense',    'import', 'Meat/Dairy',  'AUTO_CONFIRMED'),
              (DATE '2025-01-06',  50.00, 'Groceries', 'expense',    'import', 'Meat/Dairy',  'HUMAN_CONFIRMED'),
              (DATE '2025-01-07', 200.00, 'Groceries', 'expense',    'import', 'Supermarket', 'AUTO_CONFIRMED'),
              (DATE '2025-01-08',  40.00, 'Groceries', 'expense',    'import', 'Supermarket', 'PENDING_REVIEW'),
              (DATE '2025-01-09',  30.00, 'Groceries', 'expense',    'import', 'Local/Kirana','REJECTED'),
              (DATE '2025-01-10',  20.00, 'Groceries', 'expense',    'import', NULL,          NULL),
              (DATE '2025-01-11', 999.00, 'Groceries', 'investment', 'import', 'Meat/Dairy',  'AUTO_CONFIRMED'),
              (DATE '2025-02-01', 777.00, 'Groceries', 'expense',    'import', 'Meat/Dairy',  'AUTO_CONFIRMED');
            """;

    @BeforeAll
    void seedFixture() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute(FIXTURE);
        }
    }

    private static Map<String, SubcategoryTotal> byKey(List<SubcategoryTotal> rows) {
        return rows.stream().collect(Collectors.toMap(
                r -> r.getSubcategory() == null ? "(null)" : r.getSubcategory(), Function.identity()));
    }

    @Test
    void trustedLabelsCount_untrustedAmountsBucketToNull_typedVariantFiltersFlow() {
        List<SubcategoryTotal> typed = transactions.subcategoryTotalsForMonth("2025-01", "Groceries", "expense");
        Map<String, SubcategoryTotal> m = byKey(typed);

        assertThat(m.get("Meat/Dairy").getTotal()).isEqualByComparingTo("150.00");
        assertThat(m.get("Meat/Dairy").getTxnCount()).isEqualTo(2);
        assertThat(m.get("Supermarket").getTotal()).isEqualByComparingTo("200.00");    // pending 40 NOT here
        assertThat(m.get("Supermarket").getTxnCount()).isEqualTo(1);
        // pending + rejected + never-enriched: labels suppressed, money intact
        assertThat(m.get("(null)").getTotal()).isEqualByComparingTo("90.00");
        assertThat(m.get("(null)").getTxnCount()).isEqualTo(3);
        assertThat(m).doesNotContainKey("Local/Kirana");                               // rejected label never surfaces

        // invariant: split sums to the category's expense total for the month
        BigDecimal splitSum = typed.stream().map(SubcategoryTotal::getTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(splitSum).isEqualByComparingTo("440.00");                            // 150+200+90; no 999, no Feb

        // untyped variant additionally sees the investment-flow row
        List<SubcategoryTotal> untyped = transactions.subcategoryTotalsForMonth("2025-01", "Groceries");
        BigDecimal untypedSum = untyped.stream().map(SubcategoryTotal::getTotal)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(untypedSum).isEqualByComparingTo("1439.00");                         // 440 + 999
        assertThat(byKey(untyped).get("Meat/Dairy").getTotal()).isEqualByComparingTo("1149.00");
    }
}
