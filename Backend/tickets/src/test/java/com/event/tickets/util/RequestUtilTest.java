package com.event.tickets.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

@DisplayName("RequestUtil")
class RequestUtilTest {

    @Test
    @DisplayName("client IP is the socket address; X-Forwarded-For and X-Real-IP are ignored")
    void forwardingHeadersAreNotTrusted() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.7");
        request.addHeader("X-Forwarded-For", "1.2.3.4, 5.6.7.8");
        request.addHeader("X-Real-IP", "9.9.9.9");

        assertThat(RequestUtil.extractClientIp(request)).isEqualTo("203.0.113.7");
    }

    @Test
    @DisplayName("no request gives \"unknown\"")
    void noRequest() {
        assertThat(RequestUtil.extractClientIp(null)).isEqualTo("unknown");
    }
}
