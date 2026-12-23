package com.event.tickets.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The local stack runs with demo accounts and Keycloak in development mode, so it must stay
 * reachable from this computer only, and nobody may get a token without the login page.
 */
@DisplayName("The local stack is not exposed")
class LocalStackExposureTest {

    private static final Path COMPOSE = Path.of("../../docker-compose.yml");
    private static final Path REALM = Path.of("../../deploy/keycloak/event-ticket-platform-realm.json");

    @Test
    @DisplayName("every published port is bound to 127.0.0.1")
    void portsAreLocalOnly() throws Exception {
        List<String> ports = Pattern.compile("(?m)^\\s*- \"((?:[\\d.]+:)?\\d+:\\d+)\"")
                .matcher(Files.readString(COMPOSE)).results().map(m -> m.group(1)).toList();

        assertThat(ports).as("published ports").hasSizeGreaterThanOrEqualTo(5)
                .allMatch(port -> port.startsWith("127.0.0.1:"));
    }

    @Test
    @DisplayName("password login is off in the realm file and switched off on every start")
    void passwordLoginIsOff() throws Exception {
        assertThat(Files.readString(REALM))
                .contains("\"directAccessGrantsEnabled\": false")
                .doesNotContain("\"directAccessGrantsEnabled\": true");
        assertThat(Files.readString(COMPOSE))
                .contains("for APP_CLIENT in event-ticket-platform-app admin-cli")
                .contains("-r event-ticket-platform -s directAccessGrantsEnabled=false");
    }
}
