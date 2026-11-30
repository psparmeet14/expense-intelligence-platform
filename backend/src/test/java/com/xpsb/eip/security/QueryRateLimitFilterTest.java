package com.xpsb.eip.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pure unit test — no Spring context. The injectable {@link Clock} drives window
 * expiry instead of sleeping.
 */
class QueryRateLimitFilterTest {

    /** A Clock the test can advance. */
    private static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-07-17T10:00:00Z");

        void advance(Duration d) {
            now = now.plus(d);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
    }

    private final MutableClock clock = new MutableClock();
    private final QueryRateLimitFilter filter =
            new QueryRateLimitFilter(10, Duration.ofSeconds(60), clock, new ObjectMapper());

    private MockHttpServletResponse fire(String method, String uri, MockHttpSession session) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRequestURI(uri);
        request.setSession(session);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, new MockFilterChain());
        return response;
    }

    @Test
    void allowsUpToLimit_then429WithProblemDetailAndRetryAfter() throws Exception {
        MockHttpSession session = new MockHttpSession();
        for (int i = 1; i <= 10; i++) {
            assertThat(fire("POST", "/api/query", session).getStatus()).isEqualTo(200);
        }
        MockHttpServletResponse eleventh = fire("POST", "/api/query", session);
        assertThat(eleventh.getStatus()).isEqualTo(429);
        assertThat(eleventh.getContentType()).isEqualTo("application/problem+json");
        assertThat(eleventh.getHeader("Retry-After")).isNotNull();
        assertThat(eleventh.getContentAsString()).contains("rate limit");
    }

    @Test
    void windowExpiry_resetsTheBudget() throws Exception {
        MockHttpSession session = new MockHttpSession();
        for (int i = 1; i <= 10; i++) {
            fire("POST", "/api/query", session);
        }
        assertThat(fire("POST", "/api/query", session).getStatus()).isEqualTo(429);

        clock.advance(Duration.ofSeconds(61));
        assertThat(fire("POST", "/api/query", session).getStatus()).isEqualTo(200);
    }

    @Test
    void sessionsHaveIndependentBudgets() throws Exception {
        MockHttpSession first = new MockHttpSession();
        for (int i = 1; i <= 11; i++) {
            fire("POST", "/api/query", first);
        }
        assertThat(fire("POST", "/api/query", first).getStatus()).isEqualTo(429);
        assertThat(fire("POST", "/api/query", new MockHttpSession()).getStatus()).isEqualTo(200);
    }

    @Test
    void onlyPostApiQueryIsFiltered() throws Exception {
        MockHttpSession session = new MockHttpSession();
        for (int i = 1; i <= 30; i++) {
            assertThat(fire("GET", "/api/query", session).getStatus()).isEqualTo(200);
            assertThat(fire("POST", "/api/transactions", session).getStatus()).isEqualTo(200);
        }
    }
}
