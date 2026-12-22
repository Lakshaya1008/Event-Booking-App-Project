package com.event.tickets.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Passwords must come from the environment with no default: a forgotten variable has to stop the
 * app from starting, not silently log in as postgres/postgres123 or admin/admin.
 */
@DisplayName("No fallback passwords in configuration")
class NoFallbackPasswordsTest {

    private static final Pattern PASSWORD_WITH_DEFAULT =
            Pattern.compile("(?i)(password|secret)[^\\n=:]*[=:]\\s*\\$\\{[A-Z_]+:[^?}][^}]*}");

    private static final List<String> FILES = List.of(
            "src/main/resources/application.properties",
            "src/main/resources/application-prod.properties",
            "docker-compose.yml");

    @Test
    @DisplayName("no ${VAR:default} on a password or secret setting")
    void noDefaults() throws Exception {
        for (String file : FILES) {
            String text = Files.readString(Path.of(file));
            assertThat(PASSWORD_WITH_DEFAULT.matcher(text).find())
                    .as("%s must not give a password a default value", file).isFalse();
            assertThat(text).as(file).doesNotContain("postgres123}").doesNotContain(":postgres123");
        }
    }

    @Test
    @DisplayName("the checked files exist (so this test cannot pass by reading nothing)")
    void filesExist() {
        FILES.forEach(f -> assertThat(Path.of(f)).exists());
    }
}
