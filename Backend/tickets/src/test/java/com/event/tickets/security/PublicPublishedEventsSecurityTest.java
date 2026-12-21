package com.event.tickets.security;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.event.tickets.config.TestSecurityConfig;
import com.event.tickets.domain.entities.ApprovalStatus;
import com.event.tickets.domain.entities.User;
import com.event.tickets.mappers.EventMapper;
import com.event.tickets.repositories.UserRepository;
import com.event.tickets.services.EventService;
import com.event.tickets.services.KeycloakAdminService;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Published events are public. Runs the real security filter chain and UserAccessFilter
 * (filters are NOT disabled here), so it checks the actual access rules, not just the controller.
 *
 * Before: both endpoints required ATTENDEE, ORGANIZER or STAFF, so the home page could not list
 * events before login, and the event page always got 401 because the frontend's
 * getPublishedEvent() sends no token.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("Published events are public")
class PublicPublishedEventsSecurityTest {

    @Autowired private MockMvc mockMvc;

    @MockitoBean private EventService eventService;
    @MockitoBean private EventMapper eventMapper;
    @Autowired private UserRepository userRepository;
    @MockitoBean private KeycloakAdminService keycloakAdminService;

    @Test
    @DisplayName("anonymous user can list published events")
    void anonymousList() throws Exception {
        when(eventService.listPublishedEvents(any(Pageable.class))).thenReturn(Page.empty());
        mockMvc.perform(get("/api/v1/published-events")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("anonymous user can search published events")
    void anonymousSearch() throws Exception {
        when(eventService.searchPublishedEvents(any(), any(Pageable.class))).thenReturn(Page.empty());
        mockMvc.perform(get("/api/v1/published-events").param("q", "concert")).andExpect(status().isOk());
    }

    @Test
    @DisplayName("anonymous user reaches event details (404 for an unknown or unpublished event, not 401)")
    void anonymousDetails() throws Exception {
        when(eventService.getPublishedEvent(any())).thenReturn(Optional.empty());
        mockMvc.perform(get("/api/v1/published-events/" + UUID.randomUUID())).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("only GET is public: POST to the same path still needs a login")
    void postNotPublic() throws Exception {
        mockMvc.perform(post("/api/v1/published-events")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("other endpoints still need a login")
    void otherEndpointsProtected() throws Exception {
        mockMvc.perform(get("/api/v1/tickets")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/events")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("a logged-in user who is still PENDING can browse published events")
    void pendingUserCanBrowse() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = new User();
        user.setId(userId);
        user.setName("pending");
        user.setEmail("pending-" + userId + "@test.com");
        user.setApprovalStatus(ApprovalStatus.PENDING);
        userRepository.save(user);
        when(keycloakAdminService.userExists(userId)).thenReturn(true);
        when(eventService.listPublishedEvents(any(Pageable.class))).thenReturn(Page.empty());

        mockMvc.perform(get("/api/v1/published-events")
                        .with(org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors
                                .jwt().jwt((Jwt.Builder b) -> b.subject(userId.toString()))))
                .andExpect(status().isOk());
    }
}
