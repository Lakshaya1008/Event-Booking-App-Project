package com.event.tickets.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.event.tickets.config.TestSecurityConfig;
import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.User;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.KeycloakAdminService;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * POST /api/v1/auth/claim-account through the real filter chain, UserAccessFilter, controller,
 * service and database (nothing in that path is mocked except the identity provider).
 *
 * The first version of this feature asked Keycloak for the roles, and that lookup required a local
 * user row, which the endpoint exists to create: it answered 500 for every account it was built
 * for. Unit tests that mock the service did not see it. The roles now come from the token.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("POST /api/v1/auth/claim-account")
class ClaimAccountApiTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @MockitoBean private KeycloakAdminService keycloakAdminService;

    private static RequestPostProcessor token(UUID id, String email, String role) {
        return jwt().jwt(b -> b.subject(id.toString()).claim("email", email).claim("name", "Console User"))
                .authorities(new SimpleGrantedAuthority("ROLE_" + role));
    }

    @Test
    @DisplayName("a Keycloak-only ATTENDEE account gets a local record, approved, without asking Keycloak")
    void attendeeLinked() throws Exception {
        UUID id = UUID.randomUUID();
        String email = "claim-" + id + "@test.com";

        mockMvc.perform(post("/api/v1/auth/claim-account").with(token(id, email, "ATTENDEE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresApproval").value(false));

        User saved = userRepository.findById(id).orElseThrow();
        assertThat(saved.getEmail()).isEqualTo(email);
        assertThat(saved.getApprovalStatus()).isEqualTo(ApprovalStatus.APPROVED);
        verify(keycloakAdminService, never()).getUserRoles(any());
    }

    @Test
    @DisplayName("a Keycloak-only ORGANIZER account is linked but stays PENDING until an admin approves")
    void organizerPending() throws Exception {
        UUID id = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/auth/claim-account")
                        .with(token(id, "claim-org-" + id + "@test.com", "ORGANIZER")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requiresApproval").value(true));

        assertThat(userRepository.findById(id).orElseThrow().getApprovalStatus())
                .isEqualTo(ApprovalStatus.PENDING);
    }

    @Test
    @DisplayName("calling it again is harmless")
    void idempotent() throws Exception {
        UUID id = UUID.randomUUID();
        String email = "claim-twice-" + id + "@test.com";
        // once the local record exists, the filter checks that the account is still known to Keycloak
        when(keycloakAdminService.userExists(id)).thenReturn(true);

        mockMvc.perform(post("/api/v1/auth/claim-account").with(token(id, email, "ATTENDEE")))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/auth/claim-account").with(token(id, email, "ATTENDEE")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Account is already set up."));
    }

    @Test
    @DisplayName("no token: 401")
    void noToken() throws Exception {
        mockMvc.perform(post("/api/v1/auth/claim-account")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a token whose subject is not a UUID: 401")
    void badSubject() throws Exception {
        mockMvc.perform(post("/api/v1/auth/claim-account")
                        .with(jwt().jwt(b -> b.subject("not-a-uuid").claim("email", "x@test.com"))))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a token without an email is refused and nothing is saved")
    void noEmail() throws Exception {
        UUID id = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/auth/claim-account")
                        .with(jwt().jwt(b -> b.subject(id.toString()))
                                .authorities(new SimpleGrantedAuthority("ROLE_ATTENDEE"))))
                .andExpect(status().is4xxClientError());

        assertThat(userRepository.findById(id)).isEmpty();
    }
}
