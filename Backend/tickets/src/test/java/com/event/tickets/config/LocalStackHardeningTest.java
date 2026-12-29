package com.event.tickets.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

/** Settings outside the Java code that nothing else would notice if someone removed them. */
@DisplayName("Website headers and the backend health check")
class LocalStackHardeningTest {

    @Test
    @DisplayName("the website sends its browser security headers, also with cached files")
    void websiteSecurityHeaders() throws Exception {
        String nginx = Files.readString(Path.of("../../Frontend/nginx.conf"));

        assertThat(nginx).contains(
                "add_header Content-Security-Policy \"default-src 'self';",
                "frame-ancestors 'none'",
                "object-src 'none'",
                "add_header X-Content-Type-Options \"nosniff\" always;",
                "add_header X-Frame-Options \"DENY\" always;",
                "add_header Referrer-Policy \"strict-origin-when-cross-origin\" always;",
                "add_header Permissions-Policy \"camera=(self), microphone=(), geolocation=()\" always;");
        // "always" keeps the policy on error pages too
        assertThat(nginx).containsPattern("add_header Content-Security-Policy \"[^\"]+\" always;");
        assertThat(nginx).contains(
                "limit_req_zone $binary_remote_addr zone=api_per_ip:10m rate=300r/m;",
                "limit_req zone=api_per_ip burst=299 nodelay;",
                "limit_req_status 429;");
        // the cached files have their own add_header, which would otherwise drop all the headers above
        assertThat(nginx).containsPattern("location /assets/ \\{[^}]*add_header_inherit merge;");
        assertThat(nginx).doesNotContain("'unsafe-eval'", "script-src 'self' 'unsafe-inline'");
    }

    @Test
    @DisplayName("Docker judges the backend by the status code of its health page")
    void backendHealthCheck() throws Exception {
        Map<String, Map<String, Map<String, Object>>> compose =
                new Yaml().load(Files.readString(Path.of("../../docker-compose.yml")));
        Map<?, ?> healthcheck = (Map<?, ?>) compose.get("services").get("backend").get("healthcheck");

        assertThat((List<?>) healthcheck.get("test")).map(Object::toString)
                .startsWith("CMD", "curl", "-fsS")
                .endsWith("http://127.0.0.1:8081/actuator/health");
    }

    @Test
    @DisplayName("stored files are in a volume that the non-root backend user owns")
    void fileStorageVolume() throws Exception {
        String dockerfile = Files.readString(Path.of("Dockerfile"));
        Map<String, Map<String, Map<String, Object>>> compose =
                new Yaml().load(Files.readString(Path.of("../../docker-compose.yml")));

        assertThat(dockerfile).contains("ENV STORAGE_DIR=/data/files");
        assertThat(dockerfile.indexOf("install -d -o spring -g spring -m 700 /data/files"))
                .isBetween(0, dockerfile.indexOf("USER spring:spring"));
        assertThat((List<?>) compose.get("services").get("backend").get("volumes")).map(Object::toString)
                .containsExactly("file-storage:/data/files");
        assertThat(compose.get("volumes")).containsKey("file-storage");
    }
}
