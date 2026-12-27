package com.xpsb.eip.review;

import com.xpsb.eip.categorization.ConfidenceGate;
import com.xpsb.eip.categorization.Enricher;
import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.enrich.CategorizationService;
import com.xpsb.eip.categorization.enrich.EnrichmentResult;
import com.xpsb.eip.categorization.enrich.JpaMerchantMapLookup;
import com.xpsb.eip.categorization.enrich.JpaSubcategoryCatalog;
import com.xpsb.eip.repository.MerchantMapRepository;
import com.xpsb.eip.repository.TransactionRepository;
import com.xpsb.eip.repository.projection.AuditRowProjection;
import com.xpsb.eip.review.ReviewService.Group;
import com.xpsb.eip.review.ReviewService.Name;
import com.xpsb.eip.review.ReviewService.Ref;
import com.xpsb.eip.review.ReviewService.Saved;
import com.xpsb.eip.service.BadRequestException;
import com.xpsb.eip.service.UnprocessableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

/** Reviewing in groups (Phase 13.4 part C) against real Postgres. All entries invented. Each test rolls back. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.PostgreSQLDialect"
})
@Import({ReviewService.class, JpaSubcategoryCatalog.class})
@Testcontainers
class ReviewServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16")
            .waitingFor(Wait.forListeningPort());

    private static final String EATING_OUT = "Eat Out/Order";
    private static final String CAFE = "Cafe/Coffee";

    @Autowired private ReviewService review;
    @Autowired private TransactionRepository transactions;
    @Autowired private MerchantMapRepository merchantMap;
    @Autowired private JpaSubcategoryCatalog catalog;
    @Autowired private DataSource dataSource;

    private JdbcTemplate sql;

    @BeforeEach
    void setUp() {
        sql = new JdbcTemplate(dataSource);
    }

    /** An imported entry whose suggestion waits for review. */
    private Ref waiting(String date, String category, String subcategory, String description) {
        UUID id = UUID.randomUUID();
        sql.update("INSERT INTO transactions (txn_id, txn_date, amount, txn_type, category, subcategory, description, source, "
                + "raw_ref, categorization_source, categorization_confidence, categorization_status) "
                + "VALUES (?, ?::date, 37, 'expense', ?, ?, ?, 'import', ?, 'LLM', 0.55, 'PENDING_REVIEW')",
                id, date, category, subcategory, description, "test:" + id);
        return new Ref(id, 0L);
    }

    /** subcategory, status, source, confidence and version. */
    private List<Object> state(Ref ref) {
        return sql.queryForObject("SELECT subcategory, categorization_status, categorization_source, "
                + "categorization_confidence, version FROM transactions WHERE txn_id = ?", (rs, i) ->
                java.util.Arrays.asList(rs.getString(1), rs.getString(2), rs.getString(3), rs.getBigDecimal(4), rs.getLong(5)), ref.id());
    }

    private static List<Object> checkedAs(String subcategory) {
        return List.of(subcategory, "HUMAN_CONFIRMED", "HUMAN", new BigDecimal("1.00"), 1L);
    }

    private static List<Object> untouched(String subcategory) {
        return List.of(subcategory, "PENDING_REVIEW", "LLM", new BigDecimal("0.55"), 0L);
    }

    // --- groups ---------------------------------------------------------------------

    @Test
    void sameSuggestion_isOneGroup_biggestFirst_withTheMostFrequentNameFirst() {
        waiting("2026-12-04", "Transport", "Ride-hailing", "station drop");
        waiting("2026-12-10", EATING_OUT, CAFE, "mango lassi (37)");
        waiting("2026-12-20", EATING_OUT, CAFE, "airport snack");
        waiting("2026-12-12", EATING_OUT, CAFE, "Mango  Lassi");
        waiting("2026-12-01", EATING_OUT, "Restaurant", "mango lassi");       // same words, another suggestion

        List<Group> groups = review.groups();

        assertThat(groups).extracting(Group::category, Group::subcategory, Group::needsChoice, Group::count)
                .containsExactly(tuple(EATING_OUT, CAFE, false, 3), tuple(EATING_OUT, "Restaurant", false, 1),
                        tuple("Transport", "Ride-hailing", false, 1));
        assertThat(groups.get(0).names()).extracting(Name::label, Name::lastDate, n -> n.entries().size())
                .containsExactly(tuple("Mango  Lassi", LocalDate.of(2026, 12, 12), 2),
                        tuple("airport snack", LocalDate.of(2026, 12, 20), 1));
        assertThat(groups.get(0).names().get(0).lastAmount()).isEqualByComparingTo("37");
    }

    @Test
    void onlyWhatWaitsIsListed() {
        Ref done = waiting("2026-12-04", EATING_OUT, CAFE, "filter coffee");
        sql.update("UPDATE transactions SET categorization_status = 'AUTO_CONFIRMED' WHERE txn_id = ?", done.id());
        assertThat(review.groups()).isEmpty();
    }

    @Test
    void withoutAUsableSuggestion_aSubcategoryHasToBeChosen() {
        waiting("2026-12-04", EATING_OUT, null, "mango lassi");
        waiting("2026-12-05", EATING_OUT, "Not a subcategory", "airport snack");
        waiting("2026-12-06", "Rent", null, "rent");                     // has no subcategories, so nothing to choose

        assertThat(review.groups()).extracting(Group::category, Group::subcategory, Group::needsChoice, Group::count)
                .containsExactly(tuple(EATING_OUT, null, true, 2), tuple("Rent", null, false, 1));
    }

    @Test
    void entriesWithoutAName_getALineEach() {
        waiting("2026-12-04", EATING_OUT, CAFE, null);
        waiting("2026-12-05", EATING_OUT, CAFE, " ");
        assertThat(review.groups()).singleElement().satisfies(g ->
                assertThat(g.names()).extracting(Name::label).containsExactly(EATING_OUT, EATING_OUT));
    }

    // --- choosing -------------------------------------------------------------------

    @Test
    void looksRight_checksThoseEntries_andOnlyThose() {
        Ref a = waiting("2026-12-04", EATING_OUT, CAFE, "mango lassi");
        Ref b = waiting("2026-12-05", EATING_OUT, CAFE, "airport snack");
        Ref other = waiting("2026-12-06", "Transport", "Ride-hailing", "station drop");

        assertThat(review.choose(List.of(a, b), CAFE)).isEqualTo(new Saved(2, 0));

        assertThat(state(a)).isEqualTo(checkedAs(CAFE));
        assertThat(state(b)).isEqualTo(checkedAs(CAFE));
        assertThat(state(other)).isEqualTo(untouched("Ride-hailing"));
        assertThat(review.groups()).extracting(Group::category).containsExactly("Transport");
    }

    @Test
    void changingOneName_leavesTheRestOfItsGroupWaiting() {
        Ref lassi = waiting("2026-12-04", EATING_OUT, CAFE, "mango lassi");
        Ref snack = waiting("2026-12-05", EATING_OUT, CAFE, "airport snack");

        assertThat(review.choose(List.of(snack), "Restaurant")).isEqualTo(new Saved(1, 0));

        assertThat(state(snack)).isEqualTo(checkedAs("Restaurant"));
        assertThat(state(lassi)).isEqualTo(untouched(CAFE));
    }

    @Test
    void onlyTheSubcategoryChanges() {
        Ref a = waiting("2026-12-04", EATING_OUT, CAFE, "mango lassi (37)");
        Ref b = waiting("2026-12-05", EATING_OUT, CAFE, "airport snack");
        String rest = "SELECT string_agg(concat_ws('|', txn_id, txn_date, amount, txn_type, category, description, merchant, "
                + "source, raw_ref, split_status, set_aside_id), ';' ORDER BY txn_id) FROM transactions";
        String before = sql.queryForObject(rest, String.class);

        review.choose(List.of(a), "Restaurant");
        review.accept(List.of(b));

        assertThat(sql.queryForObject(rest, String.class)).isEqualTo(before);
    }

    @Test
    void anEntryChangedMeanwhile_isLeftAlone_andTheOthersAreSaved() {
        Ref a = waiting("2026-12-04", EATING_OUT, CAFE, "mango lassi");
        Ref changed = waiting("2026-12-05", EATING_OUT, CAFE, "airport snack");
        Ref stillWaiting = waiting("2026-12-06", EATING_OUT, CAFE, "filter coffee");
        transactions.chooseSubcategory(changed.id().toString(), 0, "Restaurant");   // in Activity, in another tab
        sql.update("UPDATE transactions SET subcategory = 'Food Delivery', version = 1 WHERE txn_id = ?", stillWaiting.id());
        Ref gone = new Ref(UUID.randomUUID(), 0L);

        assertThat(review.choose(List.of(a, changed, stillWaiting, gone), CAFE)).isEqualTo(new Saved(1, 3));
        assertThat(state(a)).isEqualTo(checkedAs(CAFE));
        assertThat(state(changed)).isEqualTo(checkedAs("Restaurant"));
        assertThat(state(stillWaiting).subList(0, 2)).isEqualTo(List.of("Food Delivery", "PENDING_REVIEW"));

        assertThat(review.accept(List.of(changed, stillWaiting, gone))).isEqualTo(new Saved(0, 3));
        assertThat(state(changed)).isEqualTo(checkedAs("Restaurant"));
    }

    @Test
    void anEntryNoLongerWaiting_isLeftAlone_evenAtTheVersionItHas() {
        Ref a = waiting("2026-12-04", EATING_OUT, CAFE, "mango lassi");
        review.choose(List.of(a), CAFE);
        Ref now = new Ref(a.id(), 1L);

        assertThat(review.choose(List.of(now), "Restaurant")).isEqualTo(new Saved(0, 1));
        assertThat(review.accept(List.of(now))).isEqualTo(new Saved(0, 1));
        assertThat(state(a)).isEqualTo(checkedAs(CAFE));
    }

    @Test
    void aSubcategoryThatDoesNotFit_isRefused_andNothingIsSaved() {
        Ref lassi = waiting("2026-12-04", EATING_OUT, CAFE, "mango lassi");
        Ref cab = waiting("2026-12-05", "Transport", "Ride-hailing", "station drop");
        Ref rent = waiting("2026-12-06", "Rent", null, "rent");

        for (String wrong : new String[] {"Ride-hailing", "Not a subcategory", " ", null}) {
            assertThatThrownBy(() -> review.choose(List.of(lassi), wrong)).isInstanceOf(UnprocessableException.class);
        }
        assertThatThrownBy(() -> review.choose(List.of(lassi, cab), "Other"))
                .isInstanceOf(UnprocessableException.class).hasMessageContaining("one category at a time");
        assertThatThrownBy(() -> review.choose(List.of(rent), "Other")).isInstanceOf(UnprocessableException.class);

        assertThat(state(lassi)).isEqualTo(untouched(CAFE));
        assertThat(state(cab)).isEqualTo(untouched("Ride-hailing"));
        assertThat(review.choose(List.of(rent), null)).isEqualTo(new Saved(1, 0));
    }

    @Test
    void whatWasSeenIsRequired() {
        Ref a = waiting("2026-12-04", EATING_OUT, CAFE, "mango lassi");
        List<List<Ref>> bad = java.util.Arrays.asList(null, List.of(), List.of(new Ref(a.id(), null)),
                List.of(new Ref(null, 0L)), java.util.Arrays.asList(a, null), List.of(a, a));
        for (List<Ref> refs : bad) {
            assertThatThrownBy(() -> review.choose(refs, CAFE)).isInstanceOf(BadRequestException.class);
            assertThatThrownBy(() -> review.accept(refs)).isInstanceOf(BadRequestException.class);
        }
        assertThat(state(a)).isEqualTo(untouched(CAFE));
    }

    // --- accepting ------------------------------------------------------------------

    @Test
    void acceptAll_staysOnRecordAsTheAIs_andSkipsWhatHasNoSuggestion() {
        Ref lassi = waiting("2026-12-04", EATING_OUT, CAFE, "mango lassi");
        Ref cab = waiting("2026-12-05", "Transport", "Ride-hailing", "station drop");
        Ref none = waiting("2026-12-06", EATING_OUT, null, "airport snack");

        assertThat(review.accept(List.of(lassi, cab, none))).isEqualTo(new Saved(2, 1));

        assertThat(state(lassi)).isEqualTo(List.of(CAFE, "AUTO_CONFIRMED", "LLM", new BigDecimal("0.55"), 1L));
        assertThat(state(cab)).isEqualTo(List.of("Ride-hailing", "AUTO_CONFIRMED", "LLM", new BigDecimal("0.55"), 1L));
        assertThat(state(none).get(1)).isEqualTo("PENDING_REVIEW");
    }

    // --- the enrichment job afterwards ----------------------------------------------

    @Test
    void aCheckedEntry_isNeverEnrichedAgain_andAnAcceptedOneOnlyByAFullRerun() {
        Ref checked = waiting("2026-12-04", EATING_OUT, CAFE, "mango lassi");
        Ref accepted = waiting("2026-12-05", EATING_OUT, CAFE, "airport snack");
        review.choose(List.of(checked), CAFE);
        review.accept(List.of(accepted));

        assertThat(transactions.findRowsToEnrich(false)).isEmpty();
        assertThat(transactions.findRowsToEnrich(true)).extracting(AuditRowProjection::getTxnId)
                .containsExactly(accepted.id().toString());
        assertThat(transactions.updateEnrichment(checked.id().toString(), "Clobber", "Other", "LLM",
                new BigDecimal("0.99"), "AUTO_CONFIRMED")).isZero();
        assertThat(state(checked)).isEqualTo(checkedAs(CAFE));
    }

    @Test
    void reviewingTeachesNoRule_butTheRulesAlreadyLearnedStillWork() {
        sql.update("INSERT INTO merchant_map (merchant_pattern, merchant, category, subcategory) "
                + "VALUES ('%corner cafe%', 'Corner Cafe', ?, ?)", EATING_OUT, CAFE);
        int rules = sql.queryForObject("SELECT count(*) FROM merchant_map", Integer.class);
        Ref a = waiting("2026-12-04", EATING_OUT, "Restaurant", "lunch at blue door");
        sql.update("UPDATE transactions SET merchant = 'Blue Door' WHERE txn_id = ?", a.id());
        review.choose(List.of(a), "Restaurant");
        assertThat(sql.queryForObject("SELECT count(*) FROM merchant_map", Integer.class)).isEqualTo(rules);

        Enricher llmMustNotRun = input -> {
            throw new AssertionError("LLM called for '" + input.description() + "' — rule expected");
        };
        EnrichmentResult result = new CategorizationService(new JpaMerchantMapLookup(merchantMap), llmMustNotRun, catalog,
                new ConfidenceGate(new BigDecimal("0.80"))).enrich("toast at Corner Cafe", EATING_OUT);
        assertThat(result.source()).isEqualTo(Source.RULE);
        assertThat(result.subcategory()).isEqualTo(CAFE);
    }
}
