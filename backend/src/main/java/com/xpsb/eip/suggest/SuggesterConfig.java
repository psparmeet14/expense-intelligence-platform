package com.xpsb.eip.suggest;

import com.xpsb.eip.categorization.CategorySuggester;
import com.xpsb.eip.categorization.ai.SpringAiCategorySuggester;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the LLM suggester ONLY when the chat model is enabled — i.e. the app was booted
 * with the {@code live} profile ({@code spring.ai.model.chat=openai} + OPENAI_API_KEY).
 * On a normal boot the property is {@code none}, so no suggester exists and
 * {@code SuggestService} degrades to rule-only. Keeps the app (and CI) bootable without a
 * key.
 *
 * <p>Gated on the PROPERTY, not {@code @ConditionalOnBean(ChatModel)}: a user-config
 * bean-condition is evaluated before the OpenAI auto-configuration registers the
 * ChatModel, so it would always be false. The property is present from the start.
 */
@Configuration
public class SuggesterConfig {

    @Bean
    @ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "openai")
    public CategorySuggester categorySuggester(ChatClient.Builder chatClientBuilder) {
        return new SpringAiCategorySuggester(chatClientBuilder.build());
    }
}
