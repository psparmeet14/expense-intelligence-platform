package com.xpsb.eip.review;

import com.xpsb.eip.categorization.ConfidenceGate;
import com.xpsb.eip.categorization.Enricher;
import com.xpsb.eip.categorization.enrich.CategorizationService;
import com.xpsb.eip.categorization.enrich.EnrichmentResult;
import com.xpsb.eip.categorization.enrich.JpaMerchantMapLookup;
import com.xpsb.eip.categorization.enrich.JpaSubcategoryCatalog;
import com.xpsb.eip.domain.Transaction;
import com.xpsb.eip.repository.MerchantMapRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.AuditRowProjection;
import com.xpsb.eip.service.ConflictException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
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
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The Task 3 loop end-to-end against a real Postgres (schema via Flyway):
 * a human CONFIRM persists + learns a merchant_map rule in the same transaction; the
 * next enrich run RULE-hits that merchant (zero tokens — the whole point); the
 * HUMAN_CONFIRMED row survives {@code --refresh}; and a stale edit gets a conflict.
 * ReviewService runs as a real Spring bean so its @Transactional boundary is exercised.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Import({ReviewService.class, JpaSubcategoryCatalog.class})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ReviewLoopIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    @Autowired private ReviewService reviewService;
    @Autowired private TransactionRepository transactions;
    @Autowired private MerchantMapRepository merchantMap;
    @Autowired private JpaSubcategoryCatalog catalog;
    @Autowired private DataSource dataSource;

    private static final UUID CONFIRMED = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000001");
    private static final UUID SIBLING   = UUID.fromString("aaaaaaaa-0000-0000-0000-000000000002");

    private static final String FIXTURE = """
            INSERT INTO transactions (txn_id, txn_date, amount, category, txn_type, source, description,
                                      categorization_source, categorization_confidence, categorization_status) VALUES
              ('aaaaaaaa-0000-0000-0000-000000000001', DATE '2025-02-01', 499, 'Bills', 'expense', 'import',
               'netflix subscription', 'LLM', 0.55, 'PENDING_REVIEW'),
              ('aaaaaaaa-0000-0000-0000-000000000002', DATE '2025-02-15', 499, 'Bills', 'expense', 'import',
               'netflix monthly bill', 'LLM', 0.50, 'PENDING_REVIEW');
            """;

    @BeforeAll
    void seedFixture() throws Exception {
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute(FIXTURE);
        }
    }

    @Test
    @Order(1)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void confirm_persists_learnsRule_andBumpsVersion() throws Exception {
        Transaction updated = reviewService.review(CONFIRMED,
                new ReviewCommand(ReviewAction.CONFIRM, 0L, "Netflix", "Subscriptions", null));

        assertThat(updated.getCategorizationStatus()).isEqualTo("HUMAN_CONFIRMED");
        assertThat(updated.getVersion()).isEqualTo(1L);   // optimistic-lock bump persisted

        // the rule landed in merchant_map atomically with the row
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT merchant, category, subcategory FROM merchant_map WHERE merchant_pattern = '%netflix%'")) {
            assertThat(rs.next()).as("learned rule present").isTrue();
            assertThat(rs.getString("merchant")).isEqualTo("Netflix");
            assertThat(rs.getString("category")).isEqualTo("Bills");
            assertThat(rs.getString("subcategory")).isEqualTo("Subscriptions");
        }
    }

    @Test
    @Order(2)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void nextEnrichRun_ruleHitsTheConfirmedMerchant_withoutTheLlm() {
        // the LLM must NOT be called — the learned rule should cover the sibling row
        Enricher llmMustNotRun = input -> {
            throw new AssertionError("LLM called for '" + input.description() + "' — rule expected");
        };
        CategorizationService enrich = new CategorizationService(
                new JpaMerchantMapLookup(merchantMap), llmMustNotRun, catalog,
                new ConfidenceGate(new BigDecimal("0.80")));

        List<AuditRowProjection> rows = transactions.findRowsToEnrich(false);
        assertThat(rows).extracting(AuditRowProjection::getTxnId)
                .containsExactly(SIBLING.toString());     // pending sibling only, not the confirmed row

        EnrichmentResult result = enrich.enrich(rows.get(0).getDescription(), rows.get(0).getCategory());
        transactions.updateEnrichment(rows.get(0).getTxnId(), result.merchant(), result.subcategory(),
                result.source().name(), result.confidence(), result.status().name());

        // the sibling inherited the confirmed merchant + subcategory, deterministically
        Transaction sibling = transactions.findById(SIBLING).orElseThrow();
        assertThat(sibling.getCategorizationSource()).isEqualTo("RULE");
        assertThat(sibling.getMerchant()).isEqualTo("Netflix");
        assertThat(sibling.getSubcategory()).isEqualTo("Subscriptions");
        assertThat(sibling.getCategorizationStatus()).isEqualTo("AUTO_CONFIRMED");
    }

    @Test
    @Order(3)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void humanConfirmedRow_survivesRefresh_andTheWriteGuard() {
        // --refresh must still exclude the human-confirmed row (invariant 2)
        assertThat(transactions.findRowsToEnrich(true))
                .extracting(AuditRowProjection::getTxnId)
                .doesNotContain(CONFIRMED.toString());

        // belt-and-braces: even a direct enrichment write bounces off it
        int updated = transactions.updateEnrichment(CONFIRMED.toString(), "Clobber", "Other",
                "LLM", new BigDecimal("0.99"), "AUTO_CONFIRMED");
        assertThat(updated).isZero();

        Transaction row = transactions.findById(CONFIRMED).orElseThrow();
        assertThat(row.getMerchant()).isEqualTo("Netflix");
        assertThat(row.getCategorizationStatus()).isEqualTo("HUMAN_CONFIRMED");
    }

    @Test
    @Order(4)
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void staleEdit_getsConflict() {
        // row is at version 1 after the confirm; a client that read version 0 must get 409
        assertThatThrownBy(() -> reviewService.review(CONFIRMED,
                new ReviewCommand(ReviewAction.CONFIRM, 0L, "X", "Other", null)))
                .isInstanceOf(ConflictException.class);
    }
}
