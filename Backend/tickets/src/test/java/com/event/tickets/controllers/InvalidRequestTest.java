package com.event.tickets.controllers;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.event.tickets.config.TestSecurityConfig;
import com.event.tickets.services.KeycloakAdminService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Before: each of these answered 500 "An unexpected error occurred", as if the server had failed. */
@SpringBootTest
@AutoConfigureMockMvc(addFilters = false)
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("Requests that can't be read get a clear 4xx answer")
class InvalidRequestTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private KeycloakAdminService keycloakAdminService;

    private ResultActions postEvent(String body) throws Exception {
        return mockMvc.perform(post("/api/v1/events").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    @Test
    @DisplayName("an id in the link that is not an id")
    void badIdInLink() throws Exception {
        mockMvc.perform(get("/api/v1/published-events/not-an-id"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("This link isn't valid."));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    @DisplayName("an unknown filter value")
    void badFilter() throws Exception {
        mockMvc.perform(get("/api/v1/audit").param("action", "NOPE"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The value for 'action' isn't valid."));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{bad json", ""})
    @WithMockUser(roles = "ORGANIZER")
    @DisplayName("a body that is not JSON, or no body")
    void unreadableBody(String body) throws Exception {
        postEvent(body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The request couldn't be read. Check it and try again."));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "{\"start\":\"tomorrow\"}|start",
            "{\"ticketTypes\":[{\"price\":\"free\"}]}|ticketTypes.price"})
    @WithMockUser(roles = "ORGANIZER")
    @DisplayName("a field with the wrong format is named")
    void badField(String body, String field) throws Exception {
        postEvent(body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("The value for '" + field + "' isn't valid."));
    }

    @Test
    @WithMockUser(roles = "ORGANIZER")
    @DisplayName("a body that is not sent as JSON")
    void wrongContentType() throws Exception {
        mockMvc.perform(post("/api/v1/events").contentType(MediaType.TEXT_PLAIN).content("x"))
                .andExpect(status().isUnsupportedMediaType());
    }

    @ParameterizedTest
    @ValueSource(strings = {"nope", "organizer.email", "ticketTypes", "start,asc&sort=nope"})
    @DisplayName("a field the list can't be sorted by, in the list and in the search")
    void badSort(String sort) throws Exception {
        for (String url : new String[] {"/api/v1/published-events?sort=", "/api/v1/published-events?q=jazz&sort="}) {
            mockMvc.perform(get(url + sort))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.message").value("You can't sort by this field."));
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"start,asc", "id,desc", "createdAt", "name"})
    @DisplayName("the allowed fields still work")
    void goodSort(String sort) throws Exception {
        mockMvc.perform(get("/api/v1/published-events").param("sort", sort)).andExpect(status().isOk());
    }
}
