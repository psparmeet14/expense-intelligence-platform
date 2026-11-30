package com.xpsb.eip.categorization.ai;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.categorization.CategorySuggestion;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Adapter contract, no live API: mock the ChatClient chain; assert ranking maps, the closed set is enforced, and max is honoured. */
class SpringAiCategorySuggesterTest {

    private ChatClient chatClient;
    private ChatClient.ChatClientRequestSpec request;
    private ChatClient.CallResponseSpec response;
    private SpringAiCategorySuggester adapter;

    @BeforeEach
    void setUp() {
        chatClient = mock(ChatClient.class);
        request = mock(ChatClient.ChatClientRequestSpec.class);
        response = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(request);
        when(request.system(anyString())).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.call()).thenReturn(response);
        adapter = new SpringAiCategorySuggester(chatClient);
    }

    @Test
    void mapsRanking_sortedByConfidence_dropsOutOfSet_capsAtMax_andInjectsClosedSet() {
        when(response.entity(SpringAiCategorySuggester.Ranked.class)).thenReturn(
                new SpringAiCategorySuggester.Ranked(List.of(
                        new SpringAiCategorySuggester.Ranked.Item("Groceries", new BigDecimal("0.55")),
                        new SpringAiCategorySuggester.Ranked.Item("Not A Category", new BigDecimal("0.99")), // dropped
                        new SpringAiCategorySuggester.Ranked.Item("Eat Out/Order", new BigDecimal("0.80")),
                        new SpringAiCategorySuggester.Ranked.Item("Home", new BigDecimal("0.30")))));

        List<CategorySuggestion> out = adapter.suggest("bread, eggs", 2);

        // out-of-set removed; sorted desc; capped at 2
        assertThat(out).extracting(CategorySuggestion::category).containsExactly("Eat Out/Order", "Groceries");
        assertThat(out).allSatisfy(s -> assertThat(s.subcategory()).isNull());   // LLM ranks categories only

        ArgumentCaptor<String> systemPrompt = ArgumentCaptor.forClass(String.class);
        verify(request).system(systemPrompt.capture());
        assertThat(systemPrompt.getValue()).contains(Categories.ALL.toArray(new String[0]));
    }

    @Test
    void nullResult_isEmptyList() {
        when(response.entity(SpringAiCategorySuggester.Ranked.class)).thenReturn(null);
        assertThat(adapter.suggest("x", 3)).isEmpty();
    }
}
