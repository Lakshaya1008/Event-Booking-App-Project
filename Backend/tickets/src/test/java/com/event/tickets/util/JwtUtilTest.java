package com.event.tickets.util;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("JwtUtil")
class JwtUtilTest {

    @Test
    @DisplayName("a token without a subject is refused like one with a malformed subject, not with a NullPointerException")
    void missingSubject() {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").claim("name", "x").build();

        assertThatThrownBy(() -> JwtUtil.parseUserId(jwt)).isInstanceOf(IllegalArgumentException.class);
    }
}
