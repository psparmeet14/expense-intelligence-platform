package com.xpsb.eip.categorization.enrich;

import com.xpsb.eip.categorization.CategorizationInput;
import com.xpsb.eip.categorization.ConfidenceGate;
import com.xpsb.eip.categorization.Enricher;
import com.xpsb.eip.categorization.MerchantMapLookup;
import com.xpsb.eip.categorization.MerchantSubcategory;
import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.categorization.Status;
import com.xpsb.eip.categorization.SubcategoryCatalog;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The enrich pipeline (application layer). Business rules — rule-before-LLM precedence,
 * confidence gating, taxonomy validation — live here, not in the adapter and not in SQL.
 * Framework-free apart from the wiring annotations, so it is unit-testable with stubbed
 * ports and no network.
 *
 * <p>Per row: rule layer first ({@code merchant_map} hit → trusted, zero tokens); LLM
 * fallback on a miss; validate the model's merchant + subcategory against the closed
 * taxonomy; then gate on confidence. An out-of-set subcategory is never persisted and
 * forces {@code PENDING_REVIEW}; the trusted top-level category is never touched.
 */
@Service
@Profile("enrich")
public class CategorizationService {

    private final MerchantMapLookup merchantMap;
    private final Enricher enricher;
    private final SubcategoryCatalog catalog;
    private final ConfidenceGate gate;

    public CategorizationService(MerchantMapLookup merchantMap, Enricher enricher,
                                 SubcategoryCatalog catalog, ConfidenceGate gate) {
        this.merchantMap = merchantMap;
        this.enricher = enricher;
        this.catalog = catalog;
        this.gate = gate;
    }

    public EnrichmentResult enrich(String description, String category) {
        // 1. Rule layer first — cheapest, deterministic, zero tokens. Category-scoped.
        Optional<MerchantMapLookup.MerchantMapHit> hit = merchantMap.lookup(description, category);
        if (hit.isPresent()) {
            MerchantMapLookup.MerchantMapHit rule = hit.get();
            return new EnrichmentResult(
                    blankToNull(rule.merchant()), category, resolveSubcategory(category, rule.subcategory()),
                    BigDecimal.ONE, Source.RULE, Status.AUTO_CONFIRMED, "merchant_map rule");
        }

        // 2. LLM fallback on a miss.
        Set<String> allowed = catalog.allowedFor(category);
        MerchantSubcategory extraction = enricher.enrich(
                CategorizationInput.forEnrich(description, category, List.copyOf(allowed)));
        if (extraction == null) {
            return new EnrichmentResult(null, category, null,
                    BigDecimal.ZERO, Source.LLM, Status.PENDING_REVIEW, "no result from model");
        }

        // 3. Validate against the taxonomy. Merchant is OPTIONAL for this dataset — most
        // rows are item-style remarks ("eggs", "car petrol") with no shop name, so a
        // missing merchant must not force review; validity hinges on the subcategory.
        String merchant = blankToNull(extraction.merchant());
        String proposedSub = blankToNull(extraction.subcategory());
        boolean subcategoryValid = allowed.isEmpty()
                ? proposedSub == null                          // e.g. Rent: expect none
                : proposedSub != null && allowed.contains(proposedSub);

        // 4. Gate. An out-of-set subcategory can never auto-confirm and its label is not
        // persisted; low confidence still pends even when the subcategory is valid.
        Status status = gate.evaluate(extraction.confidence(), subcategoryValid);
        String subcategory = subcategoryValid ? proposedSub : null;
        return new EnrichmentResult(merchant, category, subcategory,
                extraction.confidence(), Source.LLM, status, extraction.rationale());
    }

    /** Keep a rule's subcategory only if it is valid for the row's trusted category. */
    private String resolveSubcategory(String category, String proposed) {
        Set<String> allowed = catalog.allowedFor(category);
        String sub = blankToNull(proposed);
        if (allowed.isEmpty()) {
            return null;
        }
        return sub != null && allowed.contains(sub) ? sub : null;
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
