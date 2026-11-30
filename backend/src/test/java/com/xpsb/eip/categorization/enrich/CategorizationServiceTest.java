package com.xpsb.eip.categorization.enrich;

import com.xpsb.eip.categorization.ConfidenceGate;
import com.xpsb.eip.categorization.Enricher;
import com.xpsb.eip.categorization.MerchantMapLookup;
import com.xpsb.eip.categorization.MerchantSubcategory;
import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.Status;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class CategorizationServiceTest {

    private final ConfidenceGate gate = new ConfidenceGate(new BigDecimal("0.80"));

    // Bills has real subcategories; Rent has none.
    private final SubcategoryCatalog catalog = category -> Map.of(
            "Bills", Set.of("Insurance", "Subscriptions", "Other"),
            "Rent", Set.<String>of()
    ).getOrDefault(category, Set.of());

    private final MerchantMapLookup noRule = rules((d, c) -> Optional.empty());
    private final Enricher failIfCalled = input -> {
        throw new AssertionError("LLM must not be called");
    };

    /** Build a MerchantMapLookup from just the category-scoped lookup; enrich never calls lookupAnyCategory. */
    private static MerchantMapLookup rules(
            java.util.function.BiFunction<String, String, Optional<MerchantMapLookup.MerchantMapHit>> scoped) {
        return new MerchantMapLookup() {
            @Override public Optional<MerchantMapHit> lookup(String description, String category) {
                return scoped.apply(description, category);
            }
            @Override public Optional<MerchantMapHit> lookupAnyCategory(String description) {
                return Optional.empty();
            }
        };
    }

    private CategorizationService service(MerchantMapLookup rules, Enricher llm) {
        return new CategorizationService(rules, llm, catalog, gate);
    }

    @Test
    void ruleHit_shortCircuitsLlm_trustedAndAutoConfirmed() {
        MerchantMapLookup rule = rules((description, category) ->
                Optional.of(new MerchantMapLookup.MerchantMapHit("Netflix", "Bills", "Subscriptions")));

        EnrichmentResult r = service(rule, failIfCalled).enrich("NETFLIX.COM 499", "Bills");

        assertThat(r.source()).isEqualTo(Source.RULE);
        assertThat(r.status()).isEqualTo(Status.AUTO_CONFIRMED);
        assertThat(r.confidence()).isEqualByComparingTo("1.0");
        assertThat(r.merchant()).isEqualTo("Netflix");
        assertThat(r.subcategory()).isEqualTo("Subscriptions");
        assertThat(r.category()).isEqualTo("Bills");     // never re-classified
    }

    @Test
    void llmHighConfidenceValid_autoConfirmed() {
        Enricher llm = input -> new MerchantSubcategory("Netflix", "Subscriptions", new BigDecimal("0.95"), "streaming");

        EnrichmentResult r = service(noRule, llm).enrich("netflix", "Bills");

        assertThat(r.source()).isEqualTo(Source.LLM);
        assertThat(r.status()).isEqualTo(Status.AUTO_CONFIRMED);
        assertThat(r.merchant()).isEqualTo("Netflix");
        assertThat(r.subcategory()).isEqualTo("Subscriptions");
    }

    @Test
    void llmLowConfidenceValid_pendingReview() {
        Enricher llm = input -> new MerchantSubcategory("Corner Shop", "Other", new BigDecimal("0.55"), "unsure");

        EnrichmentResult r = service(noRule, llm).enrich("random", "Bills");

        assertThat(r.status()).isEqualTo(Status.PENDING_REVIEW);
        assertThat(r.subcategory()).isEqualTo("Other");   // valid label kept, just needs a human
    }

    @Test
    void llmOutOfSetSubcategory_forcedPending_andLabelNotPersisted() {
        // high confidence but a subcategory not valid for Bills
        Enricher llm = input -> new MerchantSubcategory("X", "Groceries", new BigDecimal("0.99"), "wrong");

        EnrichmentResult r = service(noRule, llm).enrich("x", "Bills");

        assertThat(r.status()).isEqualTo(Status.PENDING_REVIEW);
        assertThat(r.subcategory()).isNull();             // invalid label never persisted
        assertThat(r.merchant()).isEqualTo("X");
    }

    @Test
    void llmEmptyMerchant_stillAutoConfirmsWhenSubcategoryValid() {
        // merchant is optional for this dataset (item-style descriptions); a valid
        // subcategory + high confidence auto-confirms even with no merchant.
        Enricher llm = input -> new MerchantSubcategory("  ", "Subscriptions", new BigDecimal("0.99"), "no merchant");

        EnrichmentResult r = service(noRule, llm).enrich("x", "Bills");

        assertThat(r.status()).isEqualTo(Status.AUTO_CONFIRMED);
        assertThat(r.merchant()).isNull();                 // stored null, not required
        assertThat(r.subcategory()).isEqualTo("Subscriptions");
    }

    @Test
    void llmEmptyMerchantButLowConfidence_stillPending() {
        Enricher llm = input -> new MerchantSubcategory("", "Subscriptions", new BigDecimal("0.55"), "unsure");

        EnrichmentResult r = service(noRule, llm).enrich("x", "Bills");

        assertThat(r.status()).isEqualTo(Status.PENDING_REVIEW);   // confidence still gates
    }

    @Test
    void categoryWithNoSubcategories_emptySubIsValid_autoConfirmed() {
        Enricher llm = input -> new MerchantSubcategory("Landlord", "", new BigDecimal("0.95"), "rent");

        EnrichmentResult r = service(noRule, llm).enrich("monthly rent", "Rent");

        assertThat(r.status()).isEqualTo(Status.AUTO_CONFIRMED);
        assertThat(r.subcategory()).isNull();
        assertThat(r.merchant()).isEqualTo("Landlord");
    }

    @Test
    void categoryWithNoSubcategories_butModelInventedOne_forcedPending() {
        Enricher llm = input -> new MerchantSubcategory("Landlord", "Deposit", new BigDecimal("0.99"), "oops");

        EnrichmentResult r = service(noRule, llm).enrich("rent", "Rent");

        assertThat(r.status()).isEqualTo(Status.PENDING_REVIEW);
        assertThat(r.subcategory()).isNull();
    }
}
