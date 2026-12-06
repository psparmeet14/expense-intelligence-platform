package com.xpsb.eip.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

/**
 * API consumed by the Vite dev server (spec §5's "classic first-session snag").
 * Phase 6 reworked this from a {@code WebMvcConfigurer} mapping to a
 * {@link CorsConfigurationSource} bean: the security chain's CorsFilter runs BEFORE
 * authentication, which is required once auth is on — an MVC-level mapping never sees
 * the OPTIONS preflight (it 401s in the filter chain first), and credentialed requests
 * (session + XSRF cookies) need {@code allowCredentials(true)}. Both security chains
 * pick this bean up via {@code .cors(withDefaults())}. Still locked to the local dev
 * origin; in prod the app is same-origin behind the reverse proxy, so this never widens.
 */
@Configuration
public class CorsConfig {

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        // Explicit origin — "*" is illegal with credentials.
        config.setAllowedOrigins(List.of("http://localhost:5173"));
        // PUT: Phase 10 budget settings. A method missing here fails only in a real browser
        // (the preflight), never in MockMvc calls that skip it — ApiSecurityDisabledTest pins it.
        config.setAllowedMethods(List.of("GET", "POST", "PATCH", "PUT"));
        // The CSRF header must be preflight-approved or browsers strip it.
        config.setAllowedHeaders(List.of("Content-Type", "X-XSRF-TOKEN"));
        config.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
