package com.xpsb.eip.query;

import com.xpsb.eip.advisor.AdvisorService;
import com.xpsb.eip.service.SummaryService;
import com.xpsb.eip.service.TransactionQueryService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

/**
 * Wires the NL-query service only when the chat model is enabled ({@code spring.ai.model.chat=openai},
 * i.e. the {@code live} profile) — the same property gate as the suggester, so the app still boots
 * without a key (the query endpoint then reports itself unavailable rather than failing at startup).
 *
 * <p>The query client uses a mini-tier model via a SEPARATE knob ({@code eip.query.model}) from the
 * nano used for categorization: nano classifies fine but is weak at multi-step tool orchestration.
 */
@Configuration
public class QueryConfig {

    @Bean
    @ConditionalOnProperty(name = "spring.ai.model.chat", havingValue = "openai")
    public NlQueryService nlQueryService(
            ChatClient.Builder chatClientBuilder,
            SummaryService summary,
            TransactionQueryService txns,
            AdvisorService advisor,
            @Value("${eip.query.model:gpt-4.1-mini}") String model,
            @Value("${eip.query.temperature:0.0}") double temperature) {
        return new NlQueryService(chatClientBuilder.build(), summary, txns, advisor, model, temperature,
                Clock.systemDefaultZone());
    }
}
