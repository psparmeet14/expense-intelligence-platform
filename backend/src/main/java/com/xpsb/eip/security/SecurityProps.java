package com.xpsb.eip.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Phase 6 auth configuration (prefix {@code eip.security}) — the same {@code eip.*}
 * custom-property convention as {@code eip.query.*}.
 *
 * <p>Deliberately unvalidated at binding time: this bean also exists on a dev boot
 * ({@code enabled=false}) where no credentials are set. The enabled-only
 * {@code UserDetailsService} bean in {@link SecurityConfig} is the fail-fast gate —
 * it rejects blank or prefix-less password hashes with a message naming the env var.
 *
 * @param enabled        master toggle; {@code false} (base application.yml) = permit-all
 *                       dev chain, {@code true} (secure profile) = session login
 * @param owner          full-access account; password is a delegating-encoder hash
 *                       (e.g. {@code {bcrypt}$2y$10$...}), env-only, never committed
 * @param demo           read-only account for demo visitors (writes 403); left out, there is none
 * @param queryRateLimit per-session budget for POST /api/query (the token-spending endpoint)
 * @param demoLogin      Phase 9 "Try the demo": POST /api/auth/demo signs in as {@code demo} with no
 *                       password; {@code false} unless the deployment opts in (EIP_DEMO_LOGIN)
 * @param rememberMe     Phase 13.4: keeps a signed-in device signed in, restarts included; left out, a
 *                       sign-in lasts as long as the session
 * @param servePages     Phase 13.4: the app serves the built dashboard too (home profile), so its files
 *                       open without a sign-in
 */
@ConfigurationProperties(prefix = "eip.security")
public record SecurityProps(boolean enabled, Account owner, Account demo, RateLimit queryRateLimit,
                            boolean demoLogin, RememberMe rememberMe, boolean servePages) {

    public record Account(String username, String password) {}

    public record RememberMe(String key, Duration validity) {}

    public record RateLimit(int limit, Duration window) {
        public RateLimit {
            if (limit <= 0) {
                limit = 10;
            }
            if (window == null || window.isZero() || window.isNegative()) {
                window = Duration.ofMinutes(1);
            }
        }
    }
}
