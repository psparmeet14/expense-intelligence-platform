package com.xpsb.eip.categorization.enrich;

import com.xpsb.eip.categorization.ConfidenceGate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

import java.math.BigDecimal;

/**
 * Enrich-profile wiring. The HIGH-confidence threshold is config, sourced from the Task 1
 * audit — no default is hardcoded here, so it must be supplied (env
 * {@code CATEGORIZATION_CONFIDENCE_HIGH}); an absent value fails fast rather than guessing.
 */
@Configuration
@Profile("enrich")
public class EnrichConfig {

    @Bean
    public ConfidenceGate confidenceGate(
            @Value("${categorization.confidence.high}") BigDecimal highThreshold) {
        return new ConfidenceGate(highThreshold);
    }
}
