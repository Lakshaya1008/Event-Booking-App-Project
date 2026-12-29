package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

import com.event.tickets.config.SharedRateLimits;
import com.event.tickets.services.KeycloakAdminService;
import java.net.URI;
import java.time.Duration;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The shared limits through the real filter chain. The callers have no user row, so an allowed
 * request is answered 401 by UserAccessFilter: a 429 therefore came before the user query.
 */
@AutoConfigureMockMvc
@DisplayName("Shared rate limits")
class RateLimitPostgresTest extends PostgresIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate db;
    @Autowired private DataSource dataSource;
    @Autowired private SharedRateLimits limits;
    @MockitoBean private KeycloakAdminService keycloak;

    @BeforeEach
    void emptyBuckets() {
        db.update("delete from rate_limit_buckets");
        when(keycloak.userExists(any())).thenReturn(true);
    }

    private MockHttpServletResponse call(String method, String path, UUID user, String ip, String... roles)
            throws Exception {
        var authorities = java.util.Arrays.stream(roles)
                .map(r -> new SimpleGrantedAuthority("ROLE_" + r))
                .toArray(SimpleGrantedAuthority[]::new);
        return mvc.perform(request(HttpMethod.valueOf(method), URI.create(path))
                        .with(r -> {
                            r.setRemoteAddr(ip);
                            return r;
                        })
                        .with(jwt().jwt(j -> j.subject(user.toString())).authorities(authorities)))
                .andReturn().getResponse();
    }

    private void assertLimit(int allowed, String method, String path, String... roles) throws Exception {
        UUID user = UUID.randomUUID();
        for (int i = 0; i < allowed; i++) {
            assertThat(call(method, path, user, "203.0.113.1", roles).getStatus()).isEqualTo(401);
        }
        MockHttpServletResponse limited = call(method, path, user, "203.0.113.1", roles);
        assertThat(limited.getStatus()).isEqualTo(429);
        long wait = Long.parseLong(limited.getHeader("Retry-After"));
        assertThat(wait).isPositive();
        assertThat(limited.getContentAsString())
                .contains("\"code\":\"RATE_LIMITED\"", "\"details\":{\"retryAfterSeconds\":" + wait + "}");
        assertThat(call(method, path, UUID.randomUUID(), "203.0.113.1", roles).getStatus()).isEqualTo(401);
    }

    @Test
    @DisplayName("invite redemption: 10 an hour per user and per address, also with an encoded path")
    void redeem() throws Exception {
        UUID user = UUID.randomUUID();
        for (int i = 0; i < 10; i++) {
            assertThat(call("POST", "/api/v1/invites/redeem", user, "203.0.113.1").getStatus()).isEqualTo(401);
        }
        assertThat(call("POST", "/api/v1/invites/redeem", user, "203.0.113.2").getStatus()).isEqualTo(429);
        assertThat(call("POST", "/api/v1/invites/%72edeem", user, "203.0.113.2").getStatus()).isEqualTo(429);
        assertThat(call("POST", "/api/v1/invites/redeem", UUID.randomUUID(), "203.0.113.1").getStatus())
                .isEqualTo(429);
        assertThat(call("POST", "/api/v1/invites/redeem", UUID.randomUUID(), "203.0.113.3").getStatus())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("invite creation: 50 a day per creator")
    void inviteCreation() throws Exception {
        assertLimit(50, "POST", "/api/v1/invites");
    }

    @Test
    @DisplayName("exports: 5 an hour")
    void exports() throws Exception {
        assertLimit(5, "GET", "/api/v1/events/" + UUID.randomUUID() + "/sales-report.xlsx");
    }

    @Test
    @DisplayName("admin changes: 60 a minute; an admin's reads are not counted")
    void adminActions() throws Exception {
        assertLimit(60, "POST", "/api/v1/admin/approvals/" + UUID.randomUUID() + "/approve", "ADMIN");
        db.update("delete from rate_limit_buckets");
        call("GET", "/api/v1/admin/approvals", UUID.randomUUID(), "203.0.113.1", "ADMIN");
        assertThat(db.queryForObject("select count(*) from rate_limit_buckets", Integer.class)).isZero();
    }

    @Test
    @DisplayName("scans: 120 a minute per staff user")
    void scans() throws Exception {
        assertLimit(120, "POST", "/api/v1/ticket-validations");
    }

    @Test
    @DisplayName("a refused request asks Keycloak nothing")
    void noKeycloakCallWhenLimited() throws Exception {
        UUID user = UUID.randomUUID();
        db.update("insert into users (id, name, email, approval_status, created_at, updated_at) "
                + "values (?, 'x', ?, 'APPROVED', now(), now())", user, user + "@example.com");
        String path = "/api/v1/events/" + UUID.randomUUID() + "/sales-report.xlsx";
        for (int i = 0; i < 6; i++) {
            call("GET", path, user, "203.0.113.1");
        }
        verify(keycloak, org.mockito.Mockito.times(5)).userExists(user);
    }

    @Test
    @DisplayName("counts are shared between servers, and the cleanup removes only expired rows")
    void sharedAndCleanedUp() {
        assertThat(limits.tryConsume("k", 1, Duration.ofHours(1))).isZero();
        assertThat(new SharedRateLimits(dataSource).tryConsume("k", 1, Duration.ofHours(1))).isPositive();
        db.update("insert into rate_limit_buckets (id, state, expires_at) values ('old', null, 1)");

        assertThat(limits.removeExpired()).isEqualTo(1);
        assertThat(db.queryForList("select id from rate_limit_buckets", String.class)).containsExactly("k");
    }
}
