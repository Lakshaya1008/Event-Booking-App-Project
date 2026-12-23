package com.event.tickets.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.event.tickets.services.KeycloakAdminService;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.Status;

/** The health page needs no login, so it must not say what runs behind the app or why something failed. */
@DisplayName("The public health page gives nothing away")
class HealthDetailsTest {

    @Test
    @DisplayName("details are switched off in the real settings")
    void detailsAreOff() throws Exception {
        Properties settings = new Properties();
        try (InputStream in = Files.newInputStream(Path.of("src/main/resources/application.properties"))) {
            settings.load(in);
        }
        assertThat(settings.getProperty("management.endpoint.health.show-details")).isEqualTo("never");
    }

    @Test
    @DisplayName("a Keycloak failure is DOWN, without the error text")
    void keycloakErrorIsNotIncluded() {
        KeycloakAdminService keycloak = mock(KeycloakAdminService.class);
        when(keycloak.getUserCount()).thenThrow(new IllegalStateException("http://keycloak:8080 refused"));

        Health health = new KeycloakHealthIndicator(keycloak).health();

        assertThat(health.getStatus()).isEqualTo(Status.DOWN);
        assertThat(health.getDetails().toString()).doesNotContain("refused", "IllegalStateException");
    }
}
