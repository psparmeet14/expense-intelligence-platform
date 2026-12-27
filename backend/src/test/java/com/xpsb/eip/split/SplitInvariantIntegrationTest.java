package com.xpsb.eip.split;

import com.xpsb.eip.categorization.enrich.JpaSubcategoryCatalog;
import com.xpsb.eip.repository.TransactionItemRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.review.ReviewAction;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Phase 5 invariants against a real Postgres (schema via Flyway V1→V4):
 * a passing split persists items WITHOUT touching any parent financial field
 * (row-map byte-compare, the same no-mutation check as the entry IT); a failing
 * split lands PENDING_REVIEW with the proposal attached; a human-confirmed split
 * is invisible to --refresh; deleting the parent cascades the items (the
 * --replace-month safety). The extractor is a deterministic stub — no live LLM in CI.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Import({SplitService.class, JpaSubcategoryCatalog.class})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SplitInvariantIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    /** Deterministic extractor: the test decides what "the model" returns. */
    static List<ExtractedItem> stubItems = List.of();

    @TestConfiguration
    static class StubExtractor {
        @Bean
        ItemExtractor itemExtractor() {
            return (description, category, children) -> stubItems;
        }
    }

    @Autowired private SplitService splitService;
    @Autowired private TransactionRepository transactions;
    @Autowired private TransactionItemRepository items;
    @Autowired private DataSource dataSource;
    @Autowired private org.springframework.transaction.PlatformTransactionManager txManager;

    private static final UUID PARENT = UUID.fromString("10000000-0000-0000-0000-000000000001");

    @BeforeEach
    void cleanSlate() throws Exception {
        exec("DELETE FROM transaction_items");
        exec("DELETE FROM transactions");
    }

    private void insertParent(UUID id, String description, String amount) throws Exception {
        exec(("INSERT INTO transactions (txn_id, txn_date, amount, category, txn_type, source, raw_ref, description) "
                + "VALUES ('%s', DATE '2026-06-02', %s, 'Eat Out/Order', 'expense', 'import', 'import:x:%s', '%s')")
                .formatted(id, amount, id, description));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void balancedSplit_persistsItems_parentFinancialFieldsByteIdentical() throws Exception {
        insertParent(PARENT, "lunch (30) + tea (30)", "60.00");
        Map<String, String> before = parentRow(PARENT);

        stubItems = List.of(
                new ExtractedItem("lunch", new BigDecimal("30.00"), "Restaurant"),
                new ExtractedItem("tea", new BigDecimal("30.00"), null));
        var verdict = splitService.process(PARENT.toString(), 0L, "lunch (30) + tea (30)",
                new BigDecimal("60.00"), "Eat Out/Order");

        assertThat(verdict).isEqualTo(SplitValidator.Verdict.VALID);
        assertThat(scalar("SELECT split_status FROM transactions WHERE txn_id='" + PARENT + "'"))
                .isEqualTo("AUTO_CONFIRMED");
        assertThat(scalar("SELECT count(*) FROM transaction_items WHERE txn_id='" + PARENT
                + "' AND status='AUTO_CONFIRMED' AND source='LLM'")).isEqualTo("2");
        assertThat(scalar("SELECT sum(amount) FROM transaction_items WHERE txn_id='" + PARENT + "'"))
                .isEqualTo("60.00");

        // The invariant: every financial/identity field of the parent is byte-identical.
        assertThat(parentRow(PARENT)).isEqualTo(before);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void offBalanceSplit_landsPendingReview_withProposalAttached() throws Exception {
        insertParent(PARENT, "lunch (30) + tea (29)", "60.00");

        stubItems = List.of(
                new ExtractedItem("lunch", new BigDecimal("30.00"), null),
                new ExtractedItem("tea", new BigDecimal("29.00"), null));   // 59 ≠ 60 — off by one
        var verdict = splitService.process(PARENT.toString(), 0L, "lunch (30) + tea (29)",
                new BigDecimal("60.00"), "Eat Out/Order");

        assertThat(verdict).isEqualTo(SplitValidator.Verdict.NEEDS_REVIEW);
        assertThat(scalar("SELECT split_status FROM transactions WHERE txn_id='" + PARENT + "'"))
                .isEqualTo("PENDING_REVIEW");
        assertThat(scalar("SELECT count(*) FROM transaction_items WHERE txn_id='" + PARENT
                + "' AND status='PENDING_REVIEW'")).isEqualTo("2");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void humanConfirmedSplit_isInvisibleToRefresh_andItsItemsSurviveMachineDeletes() throws Exception {
        insertParent(PARENT, "lunch (30) + tea (29)", "60.00");

        // machine proposes an off-balance split → PENDING_REVIEW
        stubItems = List.of(
                new ExtractedItem("lunch", new BigDecimal("30.00"), null),
                new ExtractedItem("tea", new BigDecimal("29.00"), null));
        splitService.process(PARENT.toString(), 0L, "d", new BigDecimal("60.00"), "Eat Out/Order");

        // human fixes and confirms (30 + 30 = 60)
        long version = Long.parseLong(scalar("SELECT version FROM transactions WHERE txn_id='" + PARENT + "'"));
        splitService.review(PARENT, new SplitReviewCommand(ReviewAction.CONFIRM, version, List.of(
                new ExtractedItem("lunch", new BigDecimal("30.00"), "Restaurant"),
                new ExtractedItem("tea", new BigDecimal("30.00"), null))));

        assertThat(scalar("SELECT split_status FROM transactions WHERE txn_id='" + PARENT + "'"))
                .isEqualTo("HUMAN_CONFIRMED");
        assertThat(scalar("SELECT count(*) FROM transaction_items WHERE txn_id='" + PARENT
                + "' AND source='HUMAN' AND status='HUMAN_CONFIRMED'")).isEqualTo("2");

        // --refresh candidate scan must NOT offer this row back to the machine…
        assertThat(transactions.findRowsToSplit(true))
                .noneMatch(r -> r.getTxnId().equals(PARENT.toString()));
        // …and even a stray machine-side delete touches only LLM items.
        new org.springframework.transaction.support.TransactionTemplate(txManager)
                .executeWithoutResult(s -> items.deleteMachineItems(PARENT));
        assertThat(scalar("SELECT count(*) FROM transaction_items WHERE txn_id='" + PARENT + "'"))
                .isEqualTo("2");
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void deletingTheParent_cascadesItems_theReplaceMonthSafety() throws Exception {
        insertParent(PARENT, "lunch (30) + tea (30)", "60.00");
        stubItems = List.of(
                new ExtractedItem("lunch", new BigDecimal("30.00"), null),
                new ExtractedItem("tea", new BigDecimal("30.00"), null));
        splitService.process(PARENT.toString(), 0L, "d", new BigDecimal("60.00"), "Eat Out/Order");
        assertThat(scalar("SELECT count(*) FROM transaction_items")).isEqualTo("2");

        // the loader's --replace-month DELETE shape
        exec("DELETE FROM transactions WHERE source='import' AND to_char(txn_date,'YYYY-MM')='2026-06'");

        assertThat(scalar("SELECT count(*) FROM transaction_items")).isEqualTo("0");
    }

    // --- plumbing ---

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

    /** Every financial/identity field — split_status and version excluded on purpose. */
    private Map<String, String> parentRow(UUID id) throws Exception {
        String sql = "SELECT amount::text AS amount, txn_date::text AS txn_date, category, txn_type, "
                + "source, raw_ref, coalesce(description,'') AS description, currency, "
                + "coalesce(subcategory,'') AS subcategory, coalesce(merchant,'') AS merchant "
                + "FROM transactions WHERE txn_id='" + id + "'";
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            Map<String, String> row = new LinkedHashMap<>();
            for (String col : new String[]{"amount", "txn_date", "category", "txn_type", "source",
                    "raw_ref", "description", "currency", "subcategory", "merchant"}) {
                row.put(col, rs.getString(col));
            }
            return row;
        }
    }
}
