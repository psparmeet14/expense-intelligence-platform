package com.xpsb.eip.split.ai;

import com.xpsb.eip.split.ExtractedItem;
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

/** Adapter contract, no live API: mapping, trimming, the no-invention prompt rules. */
class SpringAiItemExtractorTest {

    private ChatClient.ChatClientRequestSpec request;
    private ChatClient.CallResponseSpec response;
    private SpringAiItemExtractor extractor;

    @BeforeEach
    void setUp() {
        ChatClient chatClient = mock(ChatClient.class);
        request = mock(ChatClient.ChatClientRequestSpec.class);
        response = mock(ChatClient.CallResponseSpec.class);
        when(chatClient.prompt()).thenReturn(request);
        when(request.system(anyString())).thenReturn(request);
        when(request.user(anyString())).thenReturn(request);
        when(request.call()).thenReturn(response);
        extractor = new SpringAiItemExtractor(chatClient);
    }

    @Test
    void mapsItems_trimsLabels_nullsBlankSubcategory_andInjectsTaxonomyIntoPrompt() {
        when(response.entity(SpringAiItemExtractor.Extraction.class)).thenReturn(
                new SpringAiItemExtractor.Extraction(List.of(
                        new SpringAiItemExtractor.Extraction.Item(" lunch ", new BigDecimal("30"), "Restaurant"),
                        new SpringAiItemExtractor.Extraction.Item("tea", new BigDecimal("30"), "  "))));

        List<ExtractedItem> out = extractor.extract("lunch (30) + tea (30)",
                "Eat Out/Order", List.of("Restaurant", "Snacks/Beverages"));

        assertThat(out).containsExactly(
                new ExtractedItem("lunch", new BigDecimal("30"), "Restaurant"),
                new ExtractedItem("tea", new BigDecimal("30"), null));

        ArgumentCaptor<String> sys = ArgumentCaptor.forClass(String.class);
        verify(request).system(sys.capture());
        assertThat(sys.getValue())
                .contains("Eat Out/Order")
                .contains("Restaurant, Snacks/Beverages")
                .contains("NEVER invent")                     // the anti-hallucination rule
                .contains("return an empty items list");      // joint amounts → empty, not guessed
    }

    @Test
    void nullExtraction_isEmptyList() {
        when(response.entity(SpringAiItemExtractor.Extraction.class)).thenReturn(null);
        assertThat(extractor.extract("x", "Bills", List.of())).isEmpty();
    }

    @Test
    void childlessCategory_promptSaysAlwaysNull() {
        when(response.entity(SpringAiItemExtractor.Extraction.class))
                .thenReturn(new SpringAiItemExtractor.Extraction(List.of()));
        extractor.extract("a (1) + b (2)", "Rent", List.of());

        ArgumentCaptor<String> sys = ArgumentCaptor.forClass(String.class);
        verify(request).system(sys.capture());
        assertThat(sys.getValue()).contains("no subcategories");
    }
}
