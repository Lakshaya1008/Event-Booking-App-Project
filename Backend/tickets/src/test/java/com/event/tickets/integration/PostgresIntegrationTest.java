package com.event.tickets.integration;

import com.event.tickets.config.TestSecurityConfig;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.junit.jupiter.api.extension.ConditionEvaluationResult;
import org.junit.jupiter.api.extension.ExecutionCondition;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.extension.ExtensionConfigurationException;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Base for tests that need a real PostgreSQL: row locks, concurrency, Flyway migrations.
 * H2 locks differently, so those tests must not run on it.
 *
 * The database is the "test-db" service of the root docker-compose.yml:
 *   docker compose up -d test-db
 *   export TEST_PG_URL=jdbc:postgresql://127.0.0.1:5544/postgres
 * (TEST_PG_USER and TEST_PG_PASSWORD are optional; the service accepts local connections without one.)
 *
 * TEST_PG_URL is required. If it is not set the tests FAIL, they are not skipped: a skipped test
 * looks like a passing one. Each test run creates its own empty database on that server and drops
 * it again at the end, so runs never see each other's data.
 */
@SpringBootTest
@Import(TestSecurityConfig.class)
@ActiveProfiles("pgtest")
@ExtendWith(PostgresIntegrationTest.PostgresAvailable.class)
public abstract class PostgresIntegrationTest {

    private static String sharedDatabaseUrl;

    /** URL of the test server. Fails the test with instructions when TEST_PG_URL is not set. */
    static String serverUrl() {
        String url = System.getenv("TEST_PG_URL");
        if (url == null || url.isBlank()) {
            throw new ExtensionConfigurationException(
                    "TEST_PG_URL is not set, so the PostgreSQL tests cannot run. Start the test database with "
                            + "`docker compose up -d test-db` and set "
                            + "TEST_PG_URL=jdbc:postgresql://127.0.0.1:5544/postgres (see README).");
        }
        return url;
    }

    static String user() {
        return System.getenv().getOrDefault("TEST_PG_USER", "postgres");
    }

    static String password() {
        return System.getenv().getOrDefault("TEST_PG_PASSWORD", "");
    }

    /** The limited database user the application runs as; the owner above runs the migrations. */
    static final String APP_USER = "ticket_app";

    private static void createAppUser() throws SQLException {
        try (Connection c = DriverManager.getConnection(serverUrl(), user(), password());
             Statement s = c.createStatement()) {
            s.execute("do $$ begin if not exists (select 1 from pg_roles where rolname = '" + APP_USER
                    + "') then create role " + APP_USER + "; end if; "
                    // Roles belong to the whole server: a user that can already log in keeps its password.
                    + "if not (select rolcanlogin from pg_roles where rolname = '" + APP_USER
                    + "') then alter role " + APP_USER + " login password '" + APP_USER + "'; end if; end $$");
        }
    }

    /** Creates an empty database on the test server and returns its JDBC URL. */
    static String createDatabase(String name) throws SQLException {
        // The migrations grant rights to the app user, so it must exist whichever test runs first.
        createAppUser();
        try (Connection c = DriverManager.getConnection(serverUrl(), user(), password());
             Statement s = c.createStatement()) {
            s.execute("create database \"" + name + "\"");
        }
        return serverUrl().replaceAll("/[^/?]+(\\?|$)", "/" + name + "$1");
    }

    /** Drops a database made by createDatabase, also when something is still connected to it. */
    static void dropDatabase(String name) {
        try (Connection c = DriverManager.getConnection(serverUrl(), user(), password());
             Statement s = c.createStatement()) {
            s.execute("drop database if exists \"" + name + "\" with (force)");
        } catch (Exception ignored) {
            // best effort: the test server is throwaway
        }
    }

    private static synchronized String sharedDatabaseUrl() {
        if (sharedDatabaseUrl == null) {
            String name = "tickets_test_" + UUID.randomUUID().toString().replace("-", "");
            try {
                sharedDatabaseUrl = createDatabase(name);
            } catch (SQLException e) {
                throw new IllegalStateException("Cannot create a database on the test server " + serverUrl()
                        + ". Is `docker compose up -d test-db` running?", e);
            }
            Runtime.getRuntime().addShutdownHook(new Thread(() -> dropDatabase(name)));
        }
        return sharedDatabaseUrl;
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", PostgresIntegrationTest::sharedDatabaseUrl);
        registry.add("spring.datasource.username", () -> APP_USER);
        registry.add("spring.datasource.password", () -> APP_USER);
        registry.add("spring.flyway.user", PostgresIntegrationTest::user);
        registry.add("spring.flyway.password", PostgresIntegrationTest::password);
    }

    public static class PostgresAvailable implements ExecutionCondition {
        @Override
        public ConditionEvaluationResult evaluateExecutionCondition(ExtensionContext context) {
            serverUrl();
            return ConditionEvaluationResult.enabled("TEST_PG_URL is set");
        }
    }
}
