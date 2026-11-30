package com.xpsb.eip.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-session fixed-window rate limit on {@code POST /api/query} — the one endpoint that
 * spends OpenAI money per call, so an unthrottled public instance is a wallet attack
 * surface (the key's hard spend cap is the backstop behind this).
 *
 * <p>Hand-rolled instead of Bucket4j: a single-user app needs a budget, not burst
 * shaping. Registered by SecurityConfig AFTER authorization, so 401/403 traffic never
 * consumes budget and anonymous clients cannot fill buckets. NOT a {@code @Component}
 * (Boot auto-registers Filter beans → it would also run outside the chain).
 *
 * <p>{@link Clock} is injected so tests drive time instead of sleeping.
 */
public final class QueryRateLimitFilter extends OncePerRequestFilter {

    private record Window(long startMs, AtomicInteger count) {}

    private static final int EVICT_ABOVE = 1000;

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final int limit;
    private final long windowMs;
    private final Clock clock;
    private final ObjectMapper objectMapper;

    public QueryRateLimitFilter(int limit, Duration window, Clock clock, ObjectMapper objectMapper) {
        this.limit = limit;
        this.windowMs = window.toMillis();
        this.clock = clock;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !("POST".equals(request.getMethod()) && "/api/query".equals(request.getRequestURI()));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        long now = clock.millis();
        String key = request.getSession(true).getId();
        // compute() makes expire-or-reuse atomic per key.
        Window window = windows.compute(key, (k, existing) ->
                existing == null || now - existing.startMs() >= windowMs
                        ? new Window(now, new AtomicInteger())
                        : existing);
        if (window.count().incrementAndGet() > limit) {
            long retryAfterS = Math.max(1, (window.startMs() + windowMs - now + 999) / 1000);
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", String.valueOf(retryAfterS));
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            objectMapper.writeValue(response.getWriter(), ProblemDetail.forStatusAndDetail(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "query rate limit reached (" + limit + " per " + windowMs / 1000 + "s) — try again shortly"));
            return;
        }
        // Cheap eviction: only when the map has grown past any plausible live-session count.
        if (windows.size() > EVICT_ABOVE) {
            windows.entrySet().removeIf(e -> now - e.getValue().startMs() >= windowMs);
        }
        filterChain.doFilter(request, response);
    }
}
