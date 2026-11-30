package com.xpsb.eip.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * "Try the demo" (Phase 9): {@code POST /api/auth/demo} signs the visitor in as the read-only
 * demo account with no password — the one-click equivalent of publishing the demo password.
 *
 * <p>Mirrors form login step for step so the session is indistinguishable from a password
 * login: the session id is rotated (fixation) and the CSRF token rotated, the context is saved
 * to the HTTP session, and the response is the same JSON identity. Sits after the CsrfFilter,
 * so the POST needs the token the SPA's mount-time {@code /api/auth/me} planted.
 *
 * <p>Installed only when {@code eip.security.demo-login=true}; otherwise the path falls through
 * to the dispatcher and 404s, so a private owner-only instance never exposes it.
 */
final class DemoLoginFilter extends OncePerRequestFilter {

    private final RequestMatcher matcher =
            PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, "/api/auth/demo");
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    private final UserDetailsService users;
    private final String demoUsername;
    private final SessionAuthenticationStrategy sessionStrategy;
    private final AuthenticationSuccessHandler successHandler;

    DemoLoginFilter(UserDetailsService users, String demoUsername,
                    SessionAuthenticationStrategy sessionStrategy, AuthenticationSuccessHandler successHandler) {
        this.users = users;
        this.demoUsername = demoUsername;
        this.sessionStrategy = sessionStrategy;
        this.successHandler = successHandler;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !matcher.matches(request);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        UserDetails demo = users.loadUserByUsername(demoUsername);
        Authentication authentication =
                UsernamePasswordAuthenticationToken.authenticated(demo, null, demo.getAuthorities());

        sessionStrategy.onAuthentication(authentication, request, response);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);

        // Like the form-login filter, answer here and stop — there is no controller behind this path.
        successHandler.onAuthenticationSuccess(request, response, authentication);
    }
}
