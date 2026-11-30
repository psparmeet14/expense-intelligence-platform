package com.xpsb.eip.categorization.ai;

import com.xpsb.eip.categorization.Categories;
import com.xpsb.eip.categorization.CategorizationInput;
import com.xpsb.eip.categorization.CategorizationResult;
import com.xpsb.eip.categorization.Categorizer;
import com.xpsb.eip.categorization.Enricher;
import com.xpsb.eip.categorization.MerchantSubcategory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.List;

/**
 * The one adapter that touches Spring AI, implementing both LLM seams: {@link Categorizer}
 * (blind audit — predict the top-level category) and {@link Enricher} (extract merchant +
 * subcategory within a known category). {@code @Profile({"audit","enrich"})} so it (and the
 * OpenAI client) is only instantiated for those jobs — normal boot never needs an API key.
 */
@Component
@Profile({"audit", "enrich"})
public class SpringAiCategorizer implements Categorizer, Enricher {

    /**
     * Spring AI's {@code ChatClient.user(String)} rejects null/blank text
     * ({@code Assert.hasText}); ~1% of expense rows have no description at all, so a
     * literal placeholder keeps them in the audit (scored, most likely as a low-
     * confidence miss) instead of crashing the whole run.
     */
    static final String NO_DESCRIPTION_PLACEHOLDER = "(no description)"; // package-private: test seam

    private final ChatClient chatClient;

    @Autowired
    public SpringAiCategorizer(ChatClient.Builder chatClientBuilder) {
        this(chatClientBuilder.build());
    }

    /** Test seam: inject a (mock) ChatClient directly. */
    SpringAiCategorizer(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    @Override
    public CategorizationResult categorize(CategorizationInput input) {
        if (input.knownCategory() != null) {
            // categorize() is the blind-audit seam; a known category means enrich() was meant.
            throw new UnsupportedOperationException("categorize() is audit-only; use enrich() for a known category");
        }
        CategorizationResult raw = chatClient.prompt()
                .system(auditSystemPrompt())
                .user(userText(input.description()))
                .call()
                .entity(CategorizationResult.class);
        return normalize(raw);
    }

    @Override
    public MerchantSubcategory enrich(CategorizationInput input) {
        if (input.knownCategory() == null) {
            throw new UnsupportedOperationException("enrich() requires a known category");
        }
        return chatClient.prompt()
                .system(enrichSystemPrompt(input.knownCategory(), input.allowedSubcategories()))
                .user(userText(input.description()))
                .call()
                .entity(MerchantSubcategory.class);
    }

    /** Spring AI's ChatClient.user(String) rejects null/blank text — substitute a placeholder. */
    private static String userText(String description) {
        return (description == null || description.isBlank()) ? NO_DESCRIPTION_PLACEHOLDER : description;
    }

    /**
     * The closed-set instruction. Injects the 11 categories and forbids inventing a
     * label; Spring AI appends the structured-output (JSON) format for the record.
     */
    static String auditSystemPrompt() {
        return """
                You are a personal-finance transaction categorizer. Given a transaction's raw \
                description, classify it into EXACTLY ONE of these top-level categories:
                %s

                Rules:
                - Choose only from the list above. Never invent or return any other label.
                - Descriptions are terse Indian personal-finance remarks; amounts in parentheses are \
                rupee values, not part of the merchant name.
                - Return the chosen category, a confidence between 0 and 1, and a one-line rationale.
                """.formatted(String.join(", ", Categories.ALL));
    }

    /**
     * Enrich instruction: the category is FIXED (never re-classified); the model only
     * extracts a merchant and picks a subcategory from the closed set valid for that
     * category. A category with no subcategories (e.g. Rent) asks for an empty one.
     */
    static String enrichSystemPrompt(String category, List<String> allowedSubcategories) {
        String subcategoryRule = allowedSubcategories.isEmpty()
                ? "- subcategory: this category has no subcategories — return an empty string."
                : "- subcategory: EXACTLY ONE of [%s]. Choose \"Other\" when unsure; never invent a label."
                        .formatted(String.join(", ", allowedSubcategories));
        return """
                You are enriching a personal-finance transaction already categorized as "%s". \
                Do NOT change the category. From the raw description, extract:
                - merchant: the normalized merchant/payee name (short, canonical), or an empty string \
                if none is identifiable.
                %s
                Descriptions are terse Indian personal-finance remarks; amounts in parentheses are \
                rupee values, not part of the merchant name. Also return a confidence between 0 and 1 \
                and a one-line rationale.
                """.formatted(category, subcategoryRule);
    }

    /** Enforce the closed set: anything not among the 11 becomes INVALID (never coerced). */
    private static CategorizationResult normalize(CategorizationResult raw) {
        if (raw == null) {
            return new CategorizationResult(Categories.INVALID, BigDecimal.ZERO, "no result from model");
        }
        if (Categories.isValid(raw.category())) {
            return raw;
        }
        return new CategorizationResult(Categories.INVALID, raw.confidence(), raw.rationale());
    }
}
