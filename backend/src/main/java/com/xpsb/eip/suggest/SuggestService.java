package com.xpsb.eip.suggest;

import com.xpsb.eip.categorization.CategorySuggester;
import com.xpsb.eip.categorization.CategorySuggestion;
import com.xpsb.eip.categorization.MerchantMapLookup;
import com.xpsb.eip.categorization.Source;
import com.xpsb.eip.ledger.PastEntries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Live categorization suggestion (Phase 3) — what the same words were filed under last time
 * (Phase 13.4), then the same rule-first → LLM-fallback order as the batch pipeline, but ranked for a human about to choose. Suggest-only: this never
 * writes; the human's final choice is persisted via {@code POST /api/transactions}.
 *
 * <p>Degrades safely (spec invariant 3): a rule miss with no LLM configured, or any LLM
 * failure/timeout, returns {@link SuggestResult#none()} — the form stays fully usable
 * with a manual choice.
 *
 * <p>Preselect policy is config-driven (the audit's per-category readiness): a rule hit
 * is deterministic → preselect; an LLM hit preselects only for a STRONG category and
 * merely offers ranked chips for the rest, forcing an explicit choice on weak ones.
 */
@Service
public class SuggestService {

    private static final Logger log = LoggerFactory.getLogger(SuggestService.class);
    private static final int MAX_SUGGESTIONS = 3;

    private final PastEntries past;
    private final MerchantMapLookup rules;
    private final ObjectProvider<CategorySuggester> suggesterProvider;
    private final Set<String> strongCategories;

    public SuggestService(PastEntries past,
                          MerchantMapLookup rules,
                          ObjectProvider<CategorySuggester> suggesterProvider,
                          @Value("${eip.suggest.strong-categories:Transport,Eat Out/Order,Groceries,Shopping & Salon}")
                          List<String> strongCategories) {
        this.past = past;
        this.rules = rules;
        this.suggesterProvider = suggesterProvider;
        this.strongCategories = Set.copyOf(strongCategories);
    }

    public SuggestResult suggest(String description) {
        if (description == null || description.isBlank()) {
            return SuggestResult.none();
        }

        // 1. The same words as an earlier entry: what the owner chose then. Recorded as RULE, like
        // the learned rules below: deterministic and free, not a model's guess.
        Optional<PastEntries.Choice> lastTime = past.lastLike(description);
        if (lastTime.isPresent()) {
            return new SuggestResult(
                    List.of(new CategorySuggestion(lastTime.get().category(), lastTime.get().subcategory(), BigDecimal.ONE)),
                    Source.RULE.name(), true);
        }

        // 2. Rules — deterministic, zero tokens; the rule proposes the category.
        Optional<MerchantMapLookup.MerchantMapHit> hit = rules.lookupAnyCategory(description);
        if (hit.isPresent()) {
            MerchantMapLookup.MerchantMapHit rule = hit.get();
            return new SuggestResult(
                    List.of(new CategorySuggestion(rule.category(), rule.subcategory(), BigDecimal.ONE)),
                    Source.RULE.name(), true);
        }

        // 3. LLM fallback — only if a chat model is wired (live profile); else degrade.
        CategorySuggester suggester = suggesterProvider.getIfAvailable();
        if (suggester == null) {
            return SuggestResult.none();
        }
        try {
            List<CategorySuggestion> ranked = suggester.suggest(description, MAX_SUGGESTIONS);
            if (ranked.isEmpty()) {
                return SuggestResult.none();
            }
            boolean preselect = strongCategories.contains(ranked.get(0).category());
            return new SuggestResult(ranked, Source.LLM.name(), preselect);
        } catch (RuntimeException e) {
            // spec invariant 3: a suggestion failure never blocks the form.
            log.debug("live suggest degraded to manual: {}", e.toString());
            return SuggestResult.none();
        }
    }
}
