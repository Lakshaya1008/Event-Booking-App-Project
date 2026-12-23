package com.event.tickets.filters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.User;
import com.event.tickets.exceptions.KeycloakOperationException;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.KeycloakAdminService;
import jakarta.servlet.FilterChain;
import java.time.Instant;
import java.util.Collections;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

/**
 * UserAccessFilter: the merge of UserProvisioningFilter and ApprovalGateFilter.
 * Every case those two filters' tests covered is kept here, plus the reason for the merge:
 * one database lookup and one Keycloak call per request instead of two of each.
 */
@DisplayName("UserAccessFilter")
class UserAccessFilterTest {

    private UserRepository userRepository;
    private KeycloakAdminService keycloak;
    private UserAccessFilter filter;
    private FilterChain chain;
    private UUID userId;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.clearContext();
        userRepository = mock(UserRepository.class);
        keycloak = mock(KeycloakAdminService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<KeycloakAdminService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenAnswer(inv -> keycloak);
        filter = new UserAccessFilter(userRepository, provider);
        chain = mock(FilterChain.class);
        userId = UUID.randomUUID();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(String subject) {
        Jwt jwt = Jwt.withTokenValue("t").header("alg", "none").subject(subject)
                .issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(3600)).build();
        SecurityContextHolder.getContext()
                .setAuthentication(new JwtAuthenticationToken(jwt, Collections.emptyList()));
    }

    private void userInDb(ApprovalStatus status) {
        User user = new User();
        user.setId(userId);
        user.setName("Bob");
        user.setEmail("bob@test.com");
        user.setApprovalStatus(status);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
    }

    private MockHttpServletResponse run(String method, String path) throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilterInternal(new MockHttpServletRequest(method, path), response, chain);
        return response;
    }

    private void assertBlocked(MockHttpServletResponse response, int status) throws Exception {
        assertThat(response.getStatus()).isEqualTo(status);
        verify(chain, never()).doFilter(any(), any());
    }

    private void assertPassed(MockHttpServletResponse response) throws Exception {
        assertThat(response.getStatus()).isEqualTo(200);
        verify(chain).doFilter(any(), any());
    }

    @Nested
    @DisplayName("approved user")
    class Approved {
        @Test
        @DisplayName("passes through")
        void passes() throws Exception {
            authenticate(userId.toString());
            userInDb(ApprovalStatus.APPROVED);
            when(keycloak.userExists(userId)).thenReturn(true);

            assertPassed(run("POST", "/api/v1/tickets"));
        }

        @Test
        @DisplayName("one database lookup and one Keycloak call per request (was two of each)")
        void singleLookup() throws Exception {
            authenticate(userId.toString());
            userInDb(ApprovalStatus.APPROVED);
            when(keycloak.userExists(userId)).thenReturn(true);

            run("GET", "/api/v1/events");

            verify(userRepository, times(1)).findById(userId);
            verify(keycloak, times(1)).userExists(userId);
        }

        @Test
        @DisplayName("never creates or changes a user")
        void readOnly() throws Exception {
            authenticate(userId.toString());
            when(userRepository.findById(userId)).thenReturn(Optional.empty());

            run("GET", "/api/v1/events");

            verify(userRepository, never()).save(any());
            verify(userRepository, never()).saveAndFlush(any());
        }
    }

    @Nested
    @DisplayName("approval gate")
    class Gate {
        @ParameterizedTest(name = "{0} user is refused with 403")
        @ValueSource(strings = {"PENDING", "REJECTED"})
        void notApproved_403(String status) throws Exception {
            authenticate(userId.toString());
            userInDb(ApprovalStatus.valueOf(status));
            when(keycloak.userExists(userId)).thenReturn(true);

            assertBlocked(run("GET", "/api/v1/events"), 403);
        }

        @ParameterizedTest(name = "PENDING user may use {0}")
        @ValueSource(strings = {
                "/api/v1/auth/register", "/api/v1/invites/redeem", "/api/v1/published-events",
                "/api/v1/published-events/123", "/actuator/health", "/swagger-ui/index.html",
                "/v3/api-docs"})
        void ungatedPaths(String path) throws Exception {
            authenticate(userId.toString());
            userInDb(ApprovalStatus.PENDING);
            when(keycloak.userExists(userId)).thenReturn(true);

            assertPassed(run("GET", path));
        }

        @Test
        @DisplayName("an ungated path still requires the user to exist")
        void ungatedPathStillChecksUser() throws Exception {
            authenticate(userId.toString());
            when(userRepository.findById(userId)).thenReturn(Optional.empty());

            assertBlocked(run("POST", "/api/v1/invites/redeem"), 401);
        }

        @Test
        @DisplayName("/api/v1/events is gated")
        void eventsIsGated() {
            assertThat(UserAccessFilter.isGated(new MockHttpServletRequest("GET", "/api/v1/events"))).isTrue();
        }

        @ParameterizedTest(name = "{0} is gated although it starts like an ungated path")
        @ValueSource(strings = {"/api/v1/authors", "/api/v1/published-events-admin", "/actuatorfoo",
                "/api/v1/invites/redeemed-list"})
        void lookAlikePathsAreGated(String path) {
            assertThat(UserAccessFilter.isGated(new MockHttpServletRequest("GET", path))).isTrue();
        }

        @Test
        @DisplayName("a context path does not turn ungated paths into gated ones")
        void contextPathIgnored() {
            MockHttpServletRequest req = new MockHttpServletRequest("GET", "/app/api/v1/auth/register");
            req.setContextPath("/app");
            assertThat(UserAccessFilter.isGated(req)).isFalse();
        }

        @Test
        @DisplayName("/swagger-ui.html and /v3/api-docs.yaml stay ungated")
        void docsFileNamesUngated() {
            assertThat(UserAccessFilter.isGated(new MockHttpServletRequest("GET", "/swagger-ui.html"))).isFalse();
            assertThat(UserAccessFilter.isGated(new MockHttpServletRequest("GET", "/v3/api-docs.yaml"))).isFalse();
        }
    }

    @Nested
    @DisplayName("account without a local record")
    class Unprovisioned {
        @Test
        @DisplayName("may call POST /api/v1/auth/claim-account to get one")
        void claimAllowed() throws Exception {
            authenticate(userId.toString());
            when(userRepository.findById(userId)).thenReturn(Optional.empty());
            assertPassed(run("POST", "/api/v1/auth/claim-account"));
        }

        @Test
        @DisplayName("everything else, including GET on that path, is still 401")
        void otherCallsStillRefused() throws Exception {
            authenticate(userId.toString());
            when(userRepository.findById(userId)).thenReturn(Optional.empty());
            assertBlocked(run("GET", "/api/v1/auth/claim-account"), 401);
        }
    }

    @Nested
    @DisplayName("user missing or broken")
    class Missing {
        @Test
        @DisplayName("not in the database: 401")
        void notInDb() throws Exception {
            authenticate(userId.toString());
            when(userRepository.findById(userId)).thenReturn(Optional.empty());

            MockHttpServletResponse response = run("GET", "/api/v1/events");

            assertBlocked(response, 401);
            assertThat(response.getContentAsString()).contains("ACCOUNT_NOT_SET_UP").doesNotContain("Please sign in");
            verify(keycloak, never()).userExists(any());
        }

        @Test
        @DisplayName("deleted in Keycloak: 401")
        void notInKeycloak() throws Exception {
            authenticate(userId.toString());
            userInDb(ApprovalStatus.APPROVED);
            when(keycloak.userExists(userId)).thenReturn(false);

            assertBlocked(run("GET", "/api/v1/events"), 401);
        }

        @Test
        @DisplayName("null approval status: 500")
        void nullStatus() throws Exception {
            authenticate(userId.toString());
            userInDb(null);

            assertBlocked(run("GET", "/api/v1/events"), 500);
        }

        @Test
        @DisplayName("subject is not a UUID: 401")
        void badSubject() throws Exception {
            authenticate("not-a-uuid");

            assertBlocked(run("GET", "/api/v1/events"), 401);
            verify(userRepository, never()).findById(any());
        }
    }

    @Nested
    @DisplayName("identity provider unreachable")
    class KeycloakDown {
        @Test
        @DisplayName("503, not 401, and the request does not go through")
        void outage503() throws Exception {
            authenticate(userId.toString());
            userInDb(ApprovalStatus.APPROVED);
            when(keycloak.userExists(userId)).thenThrow(new KeycloakOperationException("down"));

            assertBlocked(run("GET", "/api/v1/events"), 503);
        }

        @Test
        @DisplayName("503 also on ungated paths")
        void outage503Ungated() throws Exception {
            authenticate(userId.toString());
            userInDb(ApprovalStatus.PENDING);
            when(keycloak.userExists(userId)).thenThrow(new KeycloakOperationException("down"));

            assertBlocked(run("POST", "/api/v1/invites/redeem"), 503);
        }
    }

    @Nested
    @DisplayName("no JWT")
    class Anonymous {
        @Test
        @DisplayName("passes through without touching the database or Keycloak")
        void anonymous() throws Exception {
            assertPassed(run("GET", "/api/v1/published-events"));
            verify(userRepository, never()).findById(any());
            verify(keycloak, never()).userExists(any());
        }
    }
}
