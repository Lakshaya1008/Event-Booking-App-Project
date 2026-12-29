package com.event.tickets.config;

import static org.assertj.core.api.Assertions.assertThat;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@DisplayName("RateLimitingFilter")
class RateLimitingFilterTest {

    private final RateLimitingFilter filter = new RateLimitingFilter(Mockito.mock(SharedRateLimits.class));

    private int call(String remoteAddr, String forwardedFor, String path) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.setRemoteAddr(remoteAddr);
        if (forwardedFor != null) {
            request.addHeader("X-Forwarded-For", forwardedFor);
        }
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, Mockito.mock(FilterChain.class));
        return response.getStatus();
    }

    @Test
    @DisplayName("anonymous callers get 60 requests a minute on the public events list, then 429")
    void publicListIsLimited() throws Exception {
        for (int i = 0; i < 60; i++) {
            assertThat(call("203.0.113.5", null, "/api/v1/published-events")).isEqualTo(200);
        }
        assertThat(call("203.0.113.5", null, "/api/v1/published-events")).isEqualTo(429);
    }

    @Test
    @DisplayName("another client has its own allowance")
    void otherClientUnaffected() throws Exception {
        for (int i = 0; i < 61; i++) {
            call("203.0.113.6", null, "/api/v1/published-events");
        }
        assertThat(call("203.0.113.7", null, "/api/v1/published-events")).isEqualTo(200);
    }

    @Test
    @DisplayName("a changing X-Forwarded-For header does not give a caller a fresh allowance")
    void spoofedForwardedForDoesNotBypass() throws Exception {
        for (int i = 0; i < 60; i++) {
            call("203.0.113.8", "10.0.0." + i, "/api/v1/published-events");
        }
        assertThat(call("203.0.113.8", "10.9.9.9", "/api/v1/published-events")).isEqualTo(429);
    }
}
