package com.event.tickets.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.event.tickets.config.TestSecurityConfig;
import com.event.tickets.services.KeycloakAdminService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Before: a URL that matched nothing answered 500 UNEXPECTED_ERROR, because Spring 6.1+ throws
 * NoResourceFoundException, which only the catch-all handler caught. /v3/api-docs is open in the
 * security rules but not served (the docs live at /api-docs), so it reaches the 404 path anonymously.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("Unknown URLs answer 404")
class UnknownUrlTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private KeycloakAdminService keycloakAdminService;

    @Test
    @DisplayName("a URL that matches nothing is 404 ENDPOINT_NOT_FOUND, not 500")
    void unknownUrlIs404() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("ENDPOINT_NOT_FOUND"))
                .andExpect(jsonPath("$.path").value("/v3/api-docs"));
    }
}
