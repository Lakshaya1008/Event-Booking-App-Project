package com.event.tickets.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.event.tickets.config.TestSecurityConfig;
import com.event.tickets.services.KeycloakAdminService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/** The website's types are generated from Frontend/openapi.json, so it must match this API. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestSecurityConfig.class)
@ActiveProfiles("test")
@DisplayName("Frontend/openapi.json matches the API")
class OpenApiSpecTest {

    private static final Path COMMITTED = Path.of("../../Frontend/openapi.json");

    @Autowired private MockMvc mvc;
    @MockitoBean private KeycloakAdminService keycloakAdminService;

    @Test
    @DisplayName("the committed file is what the API says now")
    void committedSpecIsCurrent() throws Exception {
        String live = liveSpec();
        if (Boolean.getBoolean("openapi.write")) {
            Files.writeString(COMMITTED, live);
        }
        assertThat(Files.readString(COMMITTED).replace("\r\n", "\n"))
                .as("The API changed. In Backend/tickets run: "
                        + "./mvnw test -Dtest=OpenApiSpecTest -Dopenapi.write=true "
                        + "then commit Frontend/openapi.json")
                .isEqualTo(live);
    }

    /** Keys sorted and the server address left out, so the same API always gives the same text. */
    private String liveSpec() throws Exception {
        String body = mvc.perform(get("/api-docs")).andReturn().getResponse().getContentAsString();
        JsonMapper json = JsonMapper.builder()
                .enable(SerializationFeature.INDENT_OUTPUT, SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
                .build();
        Map<?, ?> spec = json.readValue(body, Map.class);
        spec.remove("servers");
        return json.writeValueAsString(spec).replace("\r\n", "\n") + "\n";
    }
}
