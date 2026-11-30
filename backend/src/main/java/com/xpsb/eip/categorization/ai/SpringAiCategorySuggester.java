package com.xpsb.eip.categorization.ai;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.categorization.CategorySuggester;
import com.xpsb.eip.categorization.CategorySuggestion;
import org.springframework.ai.chat.client.ChatClient;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

/**
 * LLM live-suggest adapter (Phase 3): ranks the closed set for a description. Plain class,
 * wired by {@code SuggesterConfig} only when a chat model is configured — so the app boots
 * (and unit-tests run) without an API key. Read-only: it never writes.
 */
public class SpringAiCategorySuggester implements CategorySuggester {

    private final ChatClient chatClient;

    public SpringAiCategorySuggester(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    @Override
    public List<CategorySuggestion> suggest(String description, int max) {
        Ranked raw = chatClient.prompt()
                .system(suggestSystemPrompt(max))
                .user(description == null || description.isBlank() ? "(no description)" : description)
                .call()
                .entity(Ranked.class);
        if (raw == null || raw.suggestions() == null) {
            return List.of();
        }
        return raw.suggestions().stream()
                .filter(s -> Categories.isValid(s.category()))          // closed set only
                .sorted(Comparator.comparing(Ranked.Item::confidence,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(max)
                .map(s -> new CategorySuggestion(s.category(), null,     // LLM ranks categories only
                        s.confidence() == null ? BigDecimal.ZERO : s.confidence()))
                .toList();
    }

    static String suggestSystemPrompt(int max) {
        return """
                You are a personal-finance transaction categorizer. Given a transaction's raw \
                description, return the %d most likely top-level categories from this closed set, \
                most likely first, each with a confidence between 0 and 1:
                %s

                Rules:
                - Choose only from the list above. Never invent or return any other label.
                - Descriptions are terse Indian personal-finance remarks; amounts in parentheses are \
                rupee values, not part of the merchant name.
                """.formatted(max, String.join(", ", Categories.ALL));
    }

    /** Structured-output shape the model fills. */
    record Ranked(List<Item> suggestions) {
        record Item(String category, BigDecimal confidence) {
        }
    }
}
