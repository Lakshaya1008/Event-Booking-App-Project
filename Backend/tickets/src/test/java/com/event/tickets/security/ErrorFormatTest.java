package com.event.tickets.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.event.tickets.services.KeycloakAdminService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@DisplayName("Errors have one shape")
class ErrorFormatTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private KeycloakAdminService keycloakAdminService;

    @Test
    @DisplayName("not signed in: code, message and the request's id, and nothing about how login works")
    void notSignedIn() throws Exception {
        String body = mockMvc.perform(get("/api/v1/tickets").header("X-Request-Id", "my-own-request-1"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string("X-Request-Id", "my-own-request-1"))
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.message").value("Please sign in."))
                .andExpect(jsonPath("$.requestId").value("my-own-request-1"))
                .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("possibleCauses", "solutions", "Keycloak", "path");
    }

    @Test
    @DisplayName("a missing event answers with a message, not an empty reply")
    void missingEvent() throws Exception {
        mockMvc.perform(get("/api/v1/published-events/00000000-0000-4000-8000-00000000dead"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("We couldn't find that."));
    }
}
