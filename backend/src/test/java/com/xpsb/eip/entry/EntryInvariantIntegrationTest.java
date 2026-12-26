package com.xpsb.eip.entry;

import com.xpsb.eip.categorization.enrich.JpaSubcategoryCatalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 3 mixed-source invariants against a real Postgres (schema via Flyway):
 * a create writes a proper app row, and the loader's {@code --replace-month} DELETE
 * (source='import'-scoped) wipes/reloads only import rows — app rows survive
 * byte-identical. This is the invariant that keeps the sheet sync from silently
 * destroying app entries.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Import({TransactionCreateService.class, JpaSubcategoryCatalog.class, com.xpsb.eip.setaside.SetAsideService.class})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EntryInvariantIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    @Autowired private TransactionCreateService createService;
    @Autowired private DataSource dataSource;

    // The exact DELETE the loader's --replace-month runs (scoped to source='import').
    private static final String DELETE_MONTH_IMPORT =
            "DELETE FROM transactions WHERE source='import' AND to_char(txn_date,'YYYY-MM')='2025-06'";

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void appRowPersistsCorrectly_andSurvivesReplaceMonthDelete() throws Exception {
        // an imported row for the month (has a sheet counterpart)
        exec("INSERT INTO transactions (txn_date, amount, category, txn_type, source, raw_ref) "
                + "VALUES (DATE '2025-06-10', 100, 'Groceries', 'expense', 'import', 'import:2025-06:Groceries:d10')");

        // an app-created row for the SAME month, through the real service (manual choice → HUMAN)
        CreatedTransaction app = createService.create(new CreateTransactionCommand(
                LocalDate.of(2025, 6, 15), new BigDecimal("240"), "expense",
                "Transport", "Ride-hailing", "Uber", "cab to office", null, null, null));

        Map<String, String> before = rowById(app.id());
        assertThat(before)
                .containsEntry("source", "app")
                .containsEntry("raw_ref", "app:" + app.id())
                .containsEntry("categorization_status", "HUMAN_CONFIRMED")
                .containsEntry("categorization_source", "HUMAN")
                .containsEntry("version", "0")
                .containsEntry("category", "Transport")
                .containsEntry("subcategory", "Ride-hailing");

        // simulate loader --replace-month 2025-06
        int deleted = exec(DELETE_MONTH_IMPORT);

        assertThat(deleted).isEqualTo(1);                        // only the import row went
        assertThat(rowById(app.id())).isEqualTo(before);         // app row byte-identical
        assertThat(scalar("SELECT count(*) FROM transactions WHERE source='import' AND to_char(txn_date,'YYYY-MM')='2025-06'"))
                .isEqualTo("0");
    }

    private int exec(String sql) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            return st.executeUpdate(sql);
        }
    }

    private String scalar(String sql) throws Exception {
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private Map<String, String> rowById(UUID id) throws Exception {
        String sql = "SELECT source, raw_ref, categorization_status, categorization_source, version::text AS version, "
                + "amount::text AS amount, category, coalesce(subcategory,'') AS subcategory, "
                + "coalesce(merchant,'') AS merchant, txn_type "
                + "FROM transactions WHERE txn_id='" + id + "'";
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            Map<String, String> row = new LinkedHashMap<>();
            for (String col : new String[]{"source", "raw_ref", "categorization_status", "categorization_source",
                    "version", "amount", "category", "subcategory", "merchant", "txn_type"}) {
                row.put(col, rs.getString(col));
            }
            return row;
        }
    }
}
