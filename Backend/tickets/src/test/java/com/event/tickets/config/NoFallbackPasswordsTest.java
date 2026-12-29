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
            "src/test/resources/config/application.properties",
            "../../docker-compose.yml");

    @Test
    @DisplayName("no ${VAR:default} on a password or secret setting")
    void noDefaults() throws Exception {
        for (String file : FILES) {
            String text = Files.readString(Path.of(file));
            assertThat(PASSWORD_WITH_DEFAULT.matcher(text).find())
                    .as("%s must not give a password a default value", file).isFalse();
            assertThat(text).as(file).doesNotContain("postgres123");
        }
    }

    @Test
    @DisplayName("no real-looking credentials anywhere in tracked config, scripts or docs")
    void noKnownCredentialsAnywhere() throws Exception {
        Path repoRoot = Path.of("..", "..").normalize();
        List<String> files;
        try {
            Process git = new ProcessBuilder("git", "-C", repoRoot.toString(), "ls-files").start();
            files = new String(git.getInputStream().readAllBytes()).lines().toList();
            // a non-zero exit (not a git checkout, e.g. a source archive) must skip, not pass silently
            org.junit.jupiter.api.Assumptions.assumeTrue(git.waitFor() == 0 && !files.isEmpty(),
                    "not a git checkout, nothing to scan");
        } catch (java.io.IOException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "git is not available: " + e.getMessage());
            return;
        }

        List<String> hits = new java.util.ArrayList<>();
        for (String f : files) {
            if (f.endsWith("NoFallbackPasswordsTest.java") || f.endsWith("package-lock.json")) continue;
            Path path = repoRoot.resolve(f);
            if (!Files.isRegularFile(path) || f.matches(".*\\.(png|jpg|jpeg|ico|svg|woff2?|jar|class)$")) continue;
            String text = new String(Files.readAllBytes(path), java.nio.charset.StandardCharsets.UTF_8);
            if (text.contains("postgres123")) hits.add(f + ": postgres123");
            if (Pattern.compile("eyJ[A-Za-z0-9_-]{10,}\\.eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}").matcher(text).find()) {
                hits.add(f + ": a JWT");
            }
        }
        assertThat(hits).as("files with credentials in them").isEmpty();
    }

    @Test
    @DisplayName("the checked files exist (so this test cannot pass by reading nothing)")
    void filesExist() {
        FILES.forEach(f -> assertThat(Path.of(f)).exists());
    }
}
