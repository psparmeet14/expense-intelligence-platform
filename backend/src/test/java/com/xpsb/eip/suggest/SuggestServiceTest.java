package com.xpsb.eip.suggest;

import com.xpsb.eip.categorization.CategorySuggester;
import com.xpsb.eip.categorization.CategorySuggestion;
import com.xpsb.eip.categorization.MerchantMapLookup;
import com.xpsb.eip.ledger.PastEntries;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SuggestServiceTest {

    private static final List<String> STRONG =
            List.of("Transport", "Eat Out/Order", "Groceries", "Shopping & Salon");

    private final PastEntries past = mock(PastEntries.class);
    private final MerchantMapLookup rules = mock(MerchantMapLookup.class);
    private final CategorySuggester suggester = mock(CategorySuggester.class);

    @SuppressWarnings("unchecked")
    private SuggestService service(CategorySuggester llmOrNull) {
        ObjectProvider<CategorySuggester> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(llmOrNull);
        return new SuggestService(past, rules, provider, STRONG);
    }

    private static CategorySuggestion sug(String category, String pct) {
        return new CategorySuggestion(category, null, new BigDecimal(pct));
    }

    @Test
    void theSameWordsAsAnEarlierEntry_comeFirst_andAskNobodyElse() {
        when(past.lastLike("filter coffee")).thenReturn(Optional.of(new PastEntries.Choice("Groceries", null)));

        SuggestResult r = service(suggester).suggest("filter coffee");

        assertThat(r.source()).isEqualTo("RULE");           // free and deterministic, like a learned rule
        assertThat(r.preselect()).isTrue();
        assertThat(r.suggestions()).singleElement().satisfies(s -> {
            assertThat(s.category()).isEqualTo("Groceries");
            assertThat(s.subcategory()).isNull();
        });
        verify(rules, never()).lookupAnyCategory(any());
        verify(suggester, never()).suggest(any(), anyInt());
    }

    @Test
    void ruleHit_isRuleSourced_preselected_andSkipsTheLlm() {
        when(rules.lookupAnyCategory("uber ride"))
                .thenReturn(Optional.of(new MerchantMapLookup.MerchantMapHit("Uber", "Transport", "Ride-hailing")));

        SuggestResult r = service(suggester).suggest("uber ride");

        assertThat(r.source()).isEqualTo("RULE");
        assertThat(r.preselect()).isTrue();
        assertThat(r.suggestions()).singleElement()
                .satisfies(s -> {
                    assertThat(s.category()).isEqualTo("Transport");
                    assertThat(s.subcategory()).isEqualTo("Ride-hailing");
                });
        verify(suggester, never()).suggest(any(), anyInt());
    }

    @Test
    void llmStrongTopCategory_preselects() {
        when(rules.lookupAnyCategory(any())).thenReturn(Optional.empty());
        when(suggester.suggest(any(), anyInt())).thenReturn(List.of(sug("Groceries", "0.8"), sug("Home", "0.2")));

        SuggestResult r = service(suggester).suggest("milk and eggs");

        assertThat(r.source()).isEqualTo("LLM");
        assertThat(r.preselect()).isTrue();                 // Groceries is a strong category
        assertThat(r.suggestions()).hasSize(2);
    }

    @Test
    void llmWeakTopCategory_offersChipsWithoutPreselect() {
        when(rules.lookupAnyCategory(any())).thenReturn(Optional.empty());
        when(suggester.suggest(any(), anyInt())).thenReturn(List.of(sug("Bills", "0.7"), sug("Utilities", "0.3")));

        SuggestResult r = service(suggester).suggest("phone recharge");

        assertThat(r.source()).isEqualTo("LLM");
        assertThat(r.preselect()).isFalse();                // Bills is weak — force an explicit choice
    }

    @Test
    void ruleMiss_withNoLlmConfigured_degradesToNone() {
        when(rules.lookupAnyCategory(any())).thenReturn(Optional.empty());

        SuggestResult r = service(null).suggest("something");

        assertThat(r.source()).isNull();
        assertThat(r.suggestions()).isEmpty();
        assertThat(r.preselect()).isFalse();
    }

    @Test
    void llmFailure_neverPropagates_degradesToNone() {
        when(rules.lookupAnyCategory(any())).thenReturn(Optional.empty());
        when(suggester.suggest(any(), anyInt())).thenThrow(new RuntimeException("timeout"));

        SuggestResult r = service(suggester).suggest("x");

        assertThat(r.source()).isNull();
        assertThat(r.suggestions()).isEmpty();
    }

    @Test
    void blankDescription_isNone_noLookup() {
        SuggestResult r = service(suggester).suggest("   ");

        assertThat(r.suggestions()).isEmpty();
        verify(rules, never()).lookupAnyCategory(any());
    }
}
