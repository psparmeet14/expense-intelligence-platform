package com.xpsb.eip.categorization.ai;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.categorization.CategorizationInput;
import com.xpsb.eip.categorization.CategorizationResult;
import com.xpsb.eip.categorization.MerchantSubcategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Adapter contract, no live API: mock the ChatClient fluent chain and assert the
 * prompt injects the closed set, the model's structured response maps into
 * CategorizationResult, and an out-of-set prediction is recorded INVALID.
 */
class SpringAiCategorizerTest {

    private ChatClient chatClient;
    private ChatClient.ChatClientRequestSpec request;
    private ChatClient.CallResponseSpec response;
    private SpringAiCategorizer adapter;

    @BeforeEach
    void setUp() {
        chatClient = mock(ChatClient.class);
        request = mock(ChatClient.ChatClientRequestSpec.class);
        response = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(request);
        when(request.system(anyString())).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.call()).thenReturn(response);
        adapter = new SpringAiCategorizer(chatClient);
    }

    @Test
    void promptInjectsAllElevenCategories_andMapsStructuredResult() {
        when(response.entity(CategorizationResult.class))
                .thenReturn(new CategorizationResult("Groceries", new BigDecimal("0.93"), "milk and eggs"));

        CategorizationResult result = adapter.categorize(
                CategorizationInput.forAudit("bread,eggs (110) + bananas (24.50)"));

        assertThat(result.category()).isEqualTo("Groceries");
        assertThat(result.confidence()).isEqualByComparingTo("0.93");
        assertThat(result.rationale()).isEqualTo("milk and eggs");

        // the closed set is in the system prompt; the description is the user turn
        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        verify(request).system(systemPrompt.capture());
        assertThat(systemPrompt.getValue()).contains(Categories.ALL.toArray(new String[0]));
        verify(request).user("bread,eggs (110) + bananas (24.50)");
    }

    @Test
    void outOfSetPredictionBecomesInvalid_confidencePreserved() {
        when(response.entity(CategorizationResult.class))
                .thenReturn(new CategorizationResult("Groceries Store", new BigDecimal("0.40"), "guess"));

        CategorizationResult result = adapter.categorize(CategorizationInput.forAudit("something odd"));

        assertThat(result.category()).isEqualTo(Categories.INVALID);   // not silently coerced
        assertThat(result.confidence()).isEqualByComparingTo("0.40");  // preserved for the report
    }

    @Test
    void nullDescriptionSendsPlaceholder_neverBlank() {
        // real ChatClient.user(String) throws on null/blank text (Assert.hasText) — a mocked
        // ChatClient won't catch that, so this pins the placeholder substitution explicitly.
        when(response.entity(CategorizationResult.class))
                .thenReturn(new CategorizationResult("Miscellaneous", new BigDecimal("0.20"), "no info"));

        adapter.categorize(CategorizationInput.forAudit(null));

        verify(request).user(SpringAiCategorizer.NO_DESCRIPTION_PLACEHOLDER);
    }

    @Test
    void blankDescriptionSendsPlaceholder_neverBlank() {
        when(response.entity(CategorizationResult.class))
                .thenReturn(new CategorizationResult("Miscellaneous", new BigDecimal("0.20"), "no info"));

        adapter.categorize(CategorizationInput.forAudit("   "));

        verify(request).user(SpringAiCategorizer.NO_DESCRIPTION_PLACEHOLDER);
    }

    @Test
    void categorizeIsAuditOnly_rejectsAKnownCategory() {
        // categorize() is the blind-audit method; enrich() handles a known category
        assertThatThrownBy(() -> adapter.categorize(
                CategorizationInput.forEnrich("x", "Bills", List.of())))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void enrichInjectsKnownCategoryAndAllowedSubcategories_andMapsResult() {
        when(response.entity(MerchantSubcategory.class))
                .thenReturn(new MerchantSubcategory("Netflix", "Subscriptions", new BigDecimal("0.95"), "streaming"));

        MerchantSubcategory result = adapter.enrich(CategorizationInput.forEnrich(
                "NETFLIX.COM (499)", "Bills", List.of("Insurance", "Subscriptions", "Other")));

        assertThat(result.merchant()).isEqualTo("Netflix");
        assertThat(result.subcategory()).isEqualTo("Subscriptions");
        assertThat(result.confidence()).isEqualByComparingTo("0.95");

        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        verify(request).system(systemPrompt.capture());
        // the trusted category and each allowed subcategory are in the prompt
        assertThat(systemPrompt.getValue()).contains("Bills", "Insurance", "Subscriptions", "Other");
        verify(request).user("NETFLIX.COM (499)");
    }

    @Test
    void enrichWithNoAllowedSubcategories_asksForEmptySubcategory() {
        when(response.entity(MerchantSubcategory.class))
                .thenReturn(new MerchantSubcategory("Landlord", "", new BigDecimal("0.9"), "rent"));

        adapter.enrich(CategorizationInput.forEnrich("monthly rent", "Rent", List.of()));

        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        verify(request).system(systemPrompt.capture());
        assertThat(systemPrompt.getValue()).contains("no subcategories");
    }

    @Test
    void enrichRequiresAKnownCategory() {
        assertThatThrownBy(() -> adapter.enrich(CategorizationInput.forAudit("x")))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
