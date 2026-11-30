package com.xpsb.eip.categorization.enrich;

import com.xpsb.eip.categorization.MerchantMapLookup;
import com.xpsb.eip.domain.MerchantMapRow;
import com.xpsb.eip.repository.MerchantMapRepository;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Rule layer over {@code merchant_map}. All profiles: enrich uses the category-scoped
 * {@link #lookup} (a token can't misfire across categories when the row's category is
 * known); Phase 3 live-suggest uses {@link #lookupAnyCategory} (the category isn't known
 * yet — the rule proposes it). The table grows via the human-gated seed + review CONFIRMs.
 */
@Component
public class JpaMerchantMapLookup implements MerchantMapLookup {

    private final MerchantMapRepository repository;

    public JpaMerchantMapLookup(MerchantMapRepository repository) {
        this.repository = repository;
    }

    @Override
    public Optional<MerchantMapHit> lookup(String description, String category) {
        if (blank(description) || blank(category)) {
            return Optional.empty();
        }
        return repository.findBestMatch(description, category).map(JpaMerchantMapLookup::toHit);
    }

    @Override
    public Optional<MerchantMapHit> lookupAnyCategory(String description) {
        if (blank(description)) {
            return Optional.empty();
        }
        return repository.findBestMatchAnyCategory(description).map(JpaMerchantMapLookup::toHit);
    }

    private static MerchantMapHit toHit(MerchantMapRow row) {
        // merchant comes from the explicit column (human-confirmed rules carry one;
        // curated match-only rules leave it null) — never derived from the pattern.
        return new MerchantMapHit(row.getMerchant(), row.getCategory(), row.getSubcategory());
    }

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }
}
