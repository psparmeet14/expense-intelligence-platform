package com.xpsb.eip.split;

import com.xpsb.eip.split.ai.SpringAiItemExtractor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the LLM extractor whenever the chat model is enabled ({@code spring.ai.model.chat=openai})
 * — that covers both the {@code split} batch profile AND the {@code live} web profile, so the
 * entry-time split suggestion (Phase 5 fast-follow) has an extractor. A normal keyless boot has
 * the property {@code none} → no {@link ItemExtractor} bean; {@code SplitService}'s review path
 * still works, and {@code process()}/{@code suggest()} degrade (via ObjectProvider). Gated on the
 * property, not {@code @ConditionalOnBean(ChatModel)}, for the same load-order reason as the
 * suggester.
 */
@Configuration
public class SplitConfig {

    @Bean
    @ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "openai")
    public ItemExtractor itemExtractor(ChatClient.Builder chatClientBuilder) {
        return new SpringAiItemExtractor(chatClientBuilder.build());
    }
}
