package com.xpsb.eip.suggest;

import com.xpsb.eip.categorization.CategorySuggestion;

import java.util.List;

/**
 * Result of a live-suggest call. {@code source} is {@code RULE}/{@code LLM}/{@code null}
 * (null = nothing to suggest — the UI stays fully manual). {@code preselect} tells the UI
 * whether to pre-fill the top suggestion (rule hits, or LLM hits on a strong category) or
 * merely offer ranked chips (weak categories — force an explicit choice).
 */
public record SuggestResult(List<CategorySuggestion> suggestions, String source, boolean preselect) {

    public static SuggestResult none() {
        return new SuggestResult(List.of(), null, false);
    }
}
