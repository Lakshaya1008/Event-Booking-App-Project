package com.event.tickets.integration;

import com.event.tickets.config.TestSecurityConfig;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * Base for tests that need a real PostgreSQL: row locks, concurrency, Flyway migrations.
 * H2 locks differently, so those tests must not run on it.
 *
 * Where the database comes from:
 *  - TEST_PG_URL set (e.g. jdbc:postgresql://127.0.0.1:5544/tickets_test, with TEST_PG_USER and
 *    TEST_PG_PASSWORD): that server is used. It must be empty or already migrated.
 *  - otherwise a postgres:16.16 container is started through Testcontainers (needs Docker; CI has it).
 *  - neither available: the tests are skipped, unless REQUIRE_PG=true, which makes them fail instead.
 */
@SpringBootTest
@Import(TestSecurityConfig.class)
@ActiveProfiles("pgtest")
@ExtendWith(PostgresIntegrationTest.PostgresAvailable.class)
public abstract class PostgresIntegrationTest {

    private static final String EXTERNAL_URL = System.getenv("TEST_PG_URL");
    private static PostgreSQLContainer<?> container;

    private static synchronized PostgreSQLContainer<?> container() {
        if (container == null) {
            container = new PostgreSQLContainer<>("postgres:16.16");
            container.start();
        }
        return container;
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        if (EXTERNAL_URL != null) {
            registry.add("spring.datasource.url", () -> EXTERNAL_URL);
            registry.add("spring.datasource.username",
                    () -> System.getenv().getOrDefault("TEST_PG_USER", "postgres"));
            registry.add("spring.datasource.password",
                    () -> System.getenv().getOrDefault("TEST_PG_PASSWORD", ""));
        } else {
            registry.add("spring.datasource.url", () -> container().getJdbcUrl());
            registry.add("spring.datasource.username", () -> container().getUsername());
            registry.add("spring.datasource.password", () -> container().getPassword());
        }
    }

    public static class PostgresAvailable implements ExecutionCondition {
        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
            if (EXTERNAL_URL != null) {
                return ConditionEvaluationResult.enabled("TEST_PG_URL is set");
            }
            boolean docker;
            try {
                docker = DockerClientFactory.instance().isDockerAvailable();
            } catch (Throwable t) {
                docker = false;
            }
            if (docker || "true".equals(System.getenv("REQUIRE_PG"))) {
                return ConditionEvaluationResult.enabled("Testcontainers PostgreSQL");
            }
            return ConditionEvaluationResult.disabled(
                    "No Docker and TEST_PG_URL not set: PostgreSQL tests skipped");
        }
    }
}
