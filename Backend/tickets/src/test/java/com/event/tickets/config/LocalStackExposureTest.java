package com.event.tickets.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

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
        Map<String, Map<String, Map<String, Object>>> compose = new Yaml().load(Files.readString(COMPOSE));
        List<Object> ports = compose.get("services").values().stream()
                .flatMap(service -> ((List<?>) service.getOrDefault("ports", List.of())).stream())
                .map(Object.class::cast).toList();

        assertThat(ports).as("published ports").hasSizeGreaterThanOrEqualTo(5)
                .allMatch(LocalStackExposureTest::isLocalOnly);
    }

    /** Short form ("127.0.0.1:3000:80") or long form (host_ip: 127.0.0.1); anything else counts as exposed. */
    private static boolean isLocalOnly(Object port) {
        return port instanceof Map<?, ?> longForm
                ? "127.0.0.1".equals(longForm.get("host_ip"))
                : port.toString().startsWith("127.0.0.1:");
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
