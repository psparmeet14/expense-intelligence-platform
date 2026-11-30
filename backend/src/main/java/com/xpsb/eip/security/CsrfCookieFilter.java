package com.xpsb.eip.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Forces the deferred {@link CsrfToken} to materialize on every request. Since Security 6
 * the token is lazy, and a pure-JSON API never renders it — so the {@code XSRF-TOKEN}
 * cookie would never be written and the SPA would have nothing to echo back. Touching
 * the token here triggers the {@code Set-Cookie}. Constructed inside SecurityConfig
 * (deliberately NOT a {@code @Component} — Boot auto-registers Filter beans, which would
 * run it a second time outside the chain).
 */
final class CsrfCookieFilter extends OncePerRequestFilter {

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        CsrfToken csrfToken = (CsrfToken) request.getAttribute("_csrf");
        csrfToken.getToken();
        filterChain.doFilter(request, response);
    }
}
