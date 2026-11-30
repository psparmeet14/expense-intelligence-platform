package com.xpsb.eip.categorization.enrich;

import com.xpsb.eip.categorization.ConfidenceGate;
import com.xpsb.eip.categorization.Enricher;
import com.xpsb.eip.categorization.MerchantSubcategory;
import com.xpsb.eip.repository.CategorySubcategoryRepository;
import com.xpsb.eip.repository.MerchantMapRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.AuditRowProjection;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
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
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end enrich pipeline against a real Postgres (Testcontainers, same setup as the
 * repository integration test). Uses the real JPA adapters + the writable UPDATE, with a
 * stubbed {@link Enricher} (no live API): asserts merchant/subcategory/categorization_*
 * populate with the right gating, and that a re-run is idempotent (auto-confirmed rows
 * are skipped, pending rows are retried).
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Testcontainers
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class EnrichPipelineIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    @Autowired private TransactionRepository transactions;
    @Autowired private CategorySubcategoryRepository categorySubcategories;
    @Autowired private MerchantMapRepository merchantMap;
    @Autowired private DataSource dataSource;

    private static final String T_GROCERY = "11111111-1111-1111-1111-111111111111";
    private static final String T_NETFLIX = "22222222-2222-2222-2222-222222222222";
    private static final String T_WEIRD   = "33333333-3333-3333-3333-333333333333";
    private static final String T_RENT    = "44444444-4444-4444-4444-444444444444";
    private static final String T_UBER    = "55555555-5555-5555-5555-555555555555";

    private static final String FIXTURE = """
            INSERT INTO transactions (txn_id, txn_date, amount, category, txn_type, source, description) VALUES
              ('11111111-1111-1111-1111-111111111111', DATE '2025-01-05',   100, 'Groceries', 'expense',  'import', 'Big Bazaar groceries'),
              ('22222222-2222-2222-2222-222222222222', DATE '2025-01-06',   499, 'Bills',     'expense',  'import', 'netflix subscription'),
              ('33333333-3333-3333-3333-333333333333', DATE '2025-01-07',    50, 'Bills',     'expense',  'import', 'weird thing'),
              ('44444444-4444-4444-4444-444444444444', DATE '2025-01-08', 15000, 'Rent',      'expense',  'import', 'monthly rent'),
              ('55555555-5555-5555-5555-555555555555', DATE '2025-01-09',   240, 'Transport', 'expense',  'import', 'uber ride to office'),
              -- a transfer row: out of enrich scope (money-movement), must be skipped
              ('66666666-6666-6666-6666-666666666666', DATE '2025-01-10',  5000, 'Bills',     'transfer', 'import', 'credit card bill payment');
            INSERT INTO merchant_map (merchant_pattern, category, subcategory) VALUES
              ('uber%', 'Transport', 'Ride-hailing');
            """;

    // Stub model: right on grocery/netflix/rent; empty-merchant + out-of-set on "weird".
    private final Enricher enricherStub = input -> {
        String d = input.description().toLowerCase();
        if (d.contains("big bazaar")) return new MerchantSubcategory("Big Bazaar", "Supermarket", new BigDecimal("0.95"), "grocery");
        if (d.contains("netflix"))    return new MerchantSubcategory("Netflix", "Subscriptions", new BigDecimal("0.92"), "sub");
        if (d.contains("weird"))      return new MerchantSubcategory("", "Groceries", new BigDecimal("0.99"), "bad");
        if (d.contains("rent"))       return new MerchantSubcategory("Landlord", "", new BigDecimal("0.95"), "rent");
        return new MerchantSubcategory("Unknown", "Other", new BigDecimal("0.40"), "guess");
    };

    private CategorizationService service;

    @BeforeAll
    void seedFixture() throws Exception {
        // Schema + taxonomy seed come from Flyway (migrates on context startup); just add rows.
        try (Connection c = dataSource.getConnection(); Statement st = c.createStatement()) {
            st.execute(FIXTURE);
        }
        service = new CategorizationService(
                new JpaMerchantMapLookup(merchantMap),
                enricherStub,
                new JpaSubcategoryCatalog(categorySubcategories),
                new ConfidenceGate(new BigDecimal("0.80")));
    }

    // NOT_SUPPORTED: run outside the @DataJpaTest rollback tx so each updateEnrichment
    // commits (as the real batch runner does) and the separate-connection reads see it.
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void enrichesEachRowWithGating_andReRunIsIdempotent() throws Exception {
        List<AuditRowProjection> rows = transactions.findRowsToEnrich(false);
        // 5 expense rows in scope; the transfer row is excluded (money-movement)
        assertThat(rows).hasSize(5);
        assertThat(rows).extracting(AuditRowProjection::getTxnId)
                .doesNotContain("66666666-6666-6666-6666-666666666666");

        runEnrich(rows);

        // Grocery: valid + high confidence → RULE?no, LLM auto-confirmed
        assertThat(enrichmentOf(T_GROCERY))
                .containsEntry("merchant", "Big Bazaar")
                .containsEntry("subcategory", "Supermarket")
                .containsEntry("categorization_source", "LLM")
                .containsEntry("categorization_status", "AUTO_CONFIRMED");

        // Netflix subscription in Bills → valid, auto-confirmed
        assertThat(enrichmentOf(T_NETFLIX))
                .containsEntry("subcategory", "Subscriptions")
                .containsEntry("categorization_status", "AUTO_CONFIRMED");

        // "weird": empty merchant + out-of-set subcategory → pending, invalid label not persisted
        assertThat(enrichmentOf(T_WEIRD))
                .containsEntry("merchant", null)
                .containsEntry("subcategory", null)
                .containsEntry("categorization_status", "PENDING_REVIEW");

        // Rent has no subcategories → null subcategory is valid, auto-confirmed
        assertThat(enrichmentOf(T_RENT))
                .containsEntry("merchant", "Landlord")
                .containsEntry("subcategory", null)
                .containsEntry("categorization_status", "AUTO_CONFIRMED");

        // Uber matches the merchant_map rule → RULE source, auto-confirmed, rule's subcategory
        assertThat(enrichmentOf(T_UBER))
                .containsEntry("categorization_source", "RULE")
                .containsEntry("subcategory", "Ride-hailing")
                .containsEntry("categorization_status", "AUTO_CONFIRMED");

        // Idempotent re-run: auto-confirmed rows are skipped; the pending row is retried.
        List<String> stillPending = transactions.findRowsToEnrich(false).stream()
                .map(AuditRowProjection::getTxnId).toList();
        assertThat(stillPending).contains(T_WEIRD);
        assertThat(stillPending).doesNotContain(T_GROCERY, T_NETFLIX, T_RENT, T_UBER);
    }

    private void runEnrich(List<AuditRowProjection> rows) {
        for (AuditRowProjection row : rows) {
            EnrichmentResult r = service.enrich(row.getDescription(), row.getCategory());
            transactions.updateEnrichment(row.getTxnId(), r.merchant(), r.subcategory(),
                    r.source().name(), r.confidence(), r.status().name());
        }
    }

    /** Read the enrichment columns for one row as a small string map (null-preserving). */
    private Map<String, String> enrichmentOf(String txnId) throws Exception {
        String sql = "SELECT merchant, subcategory, categorization_source, categorization_status "
                + "FROM transactions WHERE txn_id = '" + txnId + "'";
        try (Connection c = dataSource.getConnection();
             Statement st = c.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            assertThat(rs.next()).isTrue();
            Map<String, String> row = new HashMap<>();
            row.put("merchant", rs.getString("merchant"));
            row.put("subcategory", rs.getString("subcategory"));
            row.put("categorization_source", rs.getString("categorization_source"));
            row.put("categorization_status", rs.getString("categorization_status"));
            return row;
        }
    }
}
