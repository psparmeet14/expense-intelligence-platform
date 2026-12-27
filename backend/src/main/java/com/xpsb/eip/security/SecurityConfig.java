package com.xpsb.eip.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xpsb.eip.web.dto.MeResponse;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.RememberMeServices;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.rememberme.TokenBasedRememberMeServices;
import org.springframework.security.web.authentication.session.ChangeSessionIdAuthenticationStrategy;
import org.springframework.security.web.authentication.session.CompositeSessionAuthenticationStrategy;
import org.springframework.security.web.authentication.www.BasicAuthenticationFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;

import java.time.Clock;
import java.util.List;

/**
 * Phase 6 auth (see docs/specs/phase-6-auth-deployment.md, Part 1). Session-based form
 * login, two in-memory users (owner = write, demo = read + query), CSRF cookie-to-header,
 * per-session rate limit on the token-spending query endpoint.
 *
 * <p>Phase 13.4 adds the owner's own copy (the {@code home} profile): no demo account, devices that stay
 * signed in, and the dashboard's files served from here.
 *
 * <p>Two chains on one toggle ({@code eip.security.enabled}, mirroring the
 * {@code spring.ai.model.chat} none/openai flip): the real chain when enabled, and an
 * EXPLICIT permit-all chain when disabled — with starter-security on the classpath,
 * "no chain bean" would mean Boot's default locked-down chain, not openness, so dev
 * would silently grow a login.
 *
 * <p>{@code @ConditionalOnWebApplication(SERVLET)}: the audit/enrich/split batch
 * profiles boot with {@code web-application-type: none} — no servlet context, so
 * {@code HttpSecurity} doesn't exist there and this config must stay out entirely.
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableConfigurationProperties(SecurityProps.class)
public class SecurityConfig {

    /** The built dashboard, by name: anything else outside /api stays closed. */
    private static final String[] PAGES = {"/", "/index.html", "/assets/*", "/icons/*", "/manifest.webmanifest", "/sw.js"};

    // ---------- enabled: session login + role split + CSRF + rate limit ----------

    @Bean
    @ConditionalOnProperty(name = "eip.security.enabled", havingValue = "true")
    SecurityFilterChain secureChain(HttpSecurity http, SecurityProps props, ObjectMapper om,
                                    UserDetailsService users) throws Exception {
        CookieCsrfTokenRepository csrfRepository = CookieCsrfTokenRepository.withHttpOnlyFalse();
        // SPA client: JSON identity instead of the default redirects. Shared by form login and
        // the demo button so both answer identically.
        AuthenticationSuccessHandler jsonIdentity = (request, response, authentication) -> {
            response.setStatus(HttpStatus.OK.value());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            om.writeValue(response.getWriter(), MeResponse.of(authentication));
        };
        if (props.demoLogin()) {
            // Phase 9 "Try the demo". Same session hygiene form login gets from the
            // session-management + CSRF configurers: rotate the session id, then the CSRF token.
            CsrfAuthenticationStrategy csrfRotation = new CsrfAuthenticationStrategy(csrfRepository);
            csrfRotation.setRequestHandler(new SpaCsrfTokenRequestHandler());
            http.addFilterBefore(new DemoLoginFilter(users, props.demo().username(),
                            new CompositeSessionAuthenticationStrategy(List.of(
                                    new ChangeSessionIdAuthenticationStrategy(), csrfRotation)),
                            jsonIdentity),
                    UsernamePasswordAuthenticationFilter.class);
        }
        if (props.rememberMe() != null) {
            http.rememberMe(remember -> remember.rememberMeServices(rememberedDevices(props.rememberMe(), users)));
        }
        if (props.servePages()) {
            http.authorizeHttpRequests(auth -> auth.requestMatchers(HttpMethod.GET, PAGES).permitAll());
        }
        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf
                        .csrfTokenRepository(csrfRepository)
                        .csrfTokenRequestHandler(new SpaCsrfTokenRequestHandler()))
                .addFilterAfter(new CsrfCookieFilter(), BasicAuthenticationFilter.class)
                // After authorization: rejected traffic never consumes query budget.
                .addFilterAfter(new QueryRateLimitFilter(props.queryRateLimit().limit(),
                        props.queryRateLimit().window(), Clock.systemUTC(), om), AuthorizationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        // The server's own error answers. Closed, a failure would reach the browser as
                        // a 401 or 403, which means signed out. Asking for /error stays closed.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        // /api/auth/demo is open either way: with demo-login off nothing serves
                        // it and it 404s instead of advertising itself with a 401.
                        .requestMatchers("/api/auth/me", "/api/auth/login", "/api/auth/demo").permitAll()
                        // Endpoints that change something are owner-only, matched by PATH —
                        // /api/query and the two suggest endpoints are POST but read-only,
                        // so a method-based rule would wrongly block the demo role.
                        // /api/transactions is the one path serving both GET (read) and
                        // POST (write); it alone needs the method qualifier.
                        .requestMatchers(HttpMethod.POST, "/api/transactions").hasRole("OWNER")
                        .requestMatchers("/api/transactions/*/split").hasRole("OWNER")
                        // Editing the profile is a write — owner only. GET /api/profile and the
                        // read-only advisor endpoints fall through to authenticated() (demo can read).
                        .requestMatchers(HttpMethod.PATCH, "/api/profile").hasRole("OWNER")
                        // Phase 10: changing budgets is a write; GET /api/budgets stays demo-readable.
                        .requestMatchers(HttpMethod.PUT, "/api/budgets").hasRole("OWNER")
                        // Phase 12: setting the salary is a write; its GETs stay demo-readable.
                        .requestMatchers(HttpMethod.PUT, "/api/salary").hasRole("OWNER")
                        // Phase 13.3: set-asides — creating, changing and closing are writes;
                        // the list stays demo-readable. Moving an entry onto one is a write too.
                        .requestMatchers(HttpMethod.POST, "/api/set-asides", "/api/set-asides/**").hasRole("OWNER")
                        .requestMatchers(HttpMethod.PUT, "/api/set-asides/**").hasRole("OWNER")
                        .requestMatchers("/api/transactions/*/set-aside").hasRole("OWNER")
                        // Phase 13.4: changing or deleting an entry, choosing its subcategory, and
                        // "Nothing since" are writes; reading one entry and the usuals isn't.
                        .requestMatchers(HttpMethod.PUT, "/api/transactions/*").hasRole("OWNER")
                        .requestMatchers("/api/transactions/*/delete").hasRole("OWNER")
                        .requestMatchers("/api/transactions/*/subcategory").hasRole("OWNER")
                        .requestMatchers("/api/entries/caught-up").hasRole("OWNER")
                        .requestMatchers("/api/check-in/done").hasRole("OWNER")
                        // Deciding what waits for review; reading the groups isn't a write.
                        .requestMatchers(HttpMethod.POST, "/api/review/**").hasRole("OWNER")
                        .requestMatchers("/api/**").authenticated()
                        .anyRequest().denyAll())
                .formLogin(form -> form
                        .loginProcessingUrl("/api/auth/login")
                        .successHandler(jsonIdentity)
                        .failureHandler((request, response, exception) -> {
                            response.setStatus(HttpStatus.UNAUTHORIZED.value());
                            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
                            om.writeValue(response.getWriter(), ProblemDetail.forStatusAndDetail(
                                    HttpStatus.UNAUTHORIZED, "invalid username or password"));
                        }))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(HttpStatus.NO_CONTENT)))
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(new ProblemDetailAuthenticationEntryPoint(om))
                        .accessDeniedHandler(new ProblemDetailAccessDeniedHandler(om)));
        return http.build();
    }

    /**
     * Every sign-in is remembered on its device, by a cookie only the server can make: it's signed
     * with the key and the password's hash, so a new password (or key) signs every device out, and
     * nothing about devices needs storing.
     */
    private static RememberMeServices rememberedDevices(SecurityProps.RememberMe cfg, UserDetailsService users) {
        if (cfg.key() == null || cfg.key().length() < 32 || cfg.key().startsWith("${")) {
            throw new IllegalStateException("eip.security.remember-me.key must be a random text of at least 32 "
                    + "characters — set EIP_REMEMBER_KEY (openssl rand -hex 32)");
        }
        TokenBasedRememberMeServices services = new TokenBasedRememberMeServices(cfg.key(), users,
                TokenBasedRememberMeServices.RememberMeTokenAlgorithm.SHA256);
        services.setAlwaysRemember(true);
        services.setTokenValiditySeconds((int) cfg.validity().toSeconds());
        services.setUseSecureCookie(true);
        services.setCookieCustomizer(cookie -> cookie.setAttribute("SameSite", "Lax"));
        return services;
    }

    @Bean
    @ConditionalOnProperty(name = "eip.security.enabled", havingValue = "true")
    UserDetailsService users(SecurityProps props) {
        requireHash("owner", "EIP_OWNER_PASSWORD_HASH", props.owner());
        // No PasswordEncoder bean: the default delegating encoder reads the "{bcrypt}"
        // (or test "{noop}") id prefix from the stored hash itself.
        InMemoryUserDetailsManager users = new InMemoryUserDetailsManager(
                User.withUsername(props.owner().username()).password(props.owner().password())
                        .roles("OWNER").build());
        if (props.demo() != null || props.demoLogin()) {
            requireHash("demo", "EIP_DEMO_PASSWORD_HASH", props.demo());
            users.createUser(User.withUsername(props.demo().username()).password(props.demo().password())
                    .roles("DEMO").build());
        }
        return users;
    }

    /**
     * Fail at boot, not at first login: a blank hash means the env var is missing; a
     * hash without the "{id}" prefix usually means the shell mangled the {@code $}s
     * (unquoted bcrypt) — both would otherwise surface as an inexplicable 401.
     */
    private static void requireHash(String account, String envVar, SecurityProps.Account cfg) {
        if (cfg == null || cfg.password() == null || cfg.password().isBlank()
                || !cfg.password().startsWith("{")) {
            throw new IllegalStateException("eip.security." + account + ".password must be a "
                    + "delegating-encoder hash like {bcrypt}$2y$... — set " + envVar
                    + " (single-quoted: unquoted $ gets shell-mangled)");
        }
    }

    // ---------- disabled (default): the dev chain — everything open, no CSRF ----------

    @Bean
    @ConditionalOnProperty(name = "eip.security.enabled", havingValue = "false", matchIfMissing = true)
    SecurityFilterChain openChain(HttpSecurity http) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        return http.build();
    }
}
