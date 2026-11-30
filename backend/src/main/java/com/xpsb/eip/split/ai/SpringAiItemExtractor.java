package com.xpsb.eip.split.ai;

import com.xpsb.eip.split.ExtractedItem;
import com.xpsb.eip.split.ItemExtractor;
import org.springframework.ai.chat.client.ChatClient;

import java.math.BigDecimal;
import java.util.List;

/**
 * LLM extraction adapter (Phase 5, nano + temp 0 + structured output). Plain class, wired by
 * {@code SplitConfig} under the split profile only. Parses ONLY what the text states:
 * it never sees the parent amount (nothing to game — the sum gate runs outside), and the
 * prompt forbids inventing per-item amounts for joint-amount shapes.
 */
public class SpringAiItemExtractor implements ItemExtractor {

    private final ChatClient chatClient;

    public SpringAiItemExtractor(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    @Override
    public List<ExtractedItem> extract(String description, String parentCategory,
                                       List<String> allowedSubcategories) {
        Extraction raw = chatClient.prompt()
                .system(systemPrompt(parentCategory, allowedSubcategories))
                .user(description == null || description.isBlank() ? "(no description)" : description)
                .call()
                .entity(Extraction.class);
        if (raw == null || raw.items() == null) {
            return List.of();
        }
        return raw.items().stream()
                .map(i -> new ExtractedItem(
                        i.label() == null ? null : i.label().trim(),
                        i.amount(),
                        blankToNull(i.subcategory())))
                .toList();
    }

    static String systemPrompt(String parentCategory, List<String> allowedSubcategories) {
        String children = allowedSubcategories == null || allowedSubcategories.isEmpty()
                ? "(this category has no subcategories — always use null)"
                : String.join(", ", allowedSubcategories);
        return """
                You extract line items from one personal-finance transaction description. The \
                text is a terse Indian-expense cell; amounts are rupees, usually in parentheses \
                after the item words, e.g. "lunch (30) + tea (30)".

                Rules — parsing only, never inference:
                - Return ONLY items whose amount is explicitly written in the text. Copy amounts \
                exactly as written (keep decimals). NEVER invent, estimate, or divide an amount.
                - Everything since the previous amount belongs to the next amount: in \
                "bananas (20) + bread, milk (87)", "bread, milk" is ONE item at 87 — do not split \
                a joint amount across its words.
                - If the text gives one amount covering several things with no per-item figures, \
                or states no amounts at all, return an empty items list.
                - "x (10 + 15)" means two items of the same label: x at 10 and x at 15. \
                "60 (parking a) + 60 (parking b)" means parking a at 60 and parking b at 60. \
                Shorthand like "25k" means 25000.
                - Labels: the item words as written, trimmed, without the amount.
                - subcategory: this transaction's category is "%s". If an item clearly belongs to \
                one of the allowed subcategories, COPY the value exactly as written below; for \
                anything else use null. NEVER invent a subcategory ("Breakfast", "Dairy", …) — \
                null is always acceptable. Allowed: %s.
                """.formatted(parentCategory, children);
    }

    static String blankToNull(String s) {
        if (s == null) {
            return null;
        }
        String t = s.trim();
        return t.isEmpty() || t.equalsIgnoreCase("null") ? null : t;
    }

    /** Structured-output shape the model fills. */
    record Extraction(List<Item> items) {
        record Item(String label, BigDecimal amount, String subcategory) {
        }
    }
}
